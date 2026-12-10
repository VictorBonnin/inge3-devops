"""RabbitMQ subscriber of pricing-service (same delivery policy as insurance-service).

- success or duplicate: ack;
- permanent error: publish to ``events.dead-letter`` (confirmed), then ack;
- transient error: reject without requeue -> ``events.retry`` -> TTL -> queue;
- last attempt: dead letter, then ack;
- Redis unavailable: pause, then nack with requeue (no attempt consumed).

The consumer runs in a daemon thread: the HTTP API never depends on it.
"""

from __future__ import annotations

import json
import logging
import threading
import time
from dataclasses import dataclass
from datetime import UTC, datetime
from typing import Any

from app.demand import DemandStore, PermanentEventError, apply_rental_event

logger = logging.getLogger(__name__)

try:  # redis is optional for the unit tests of the decision logic
    from redis.exceptions import ConnectionError as RedisConnectionError
    from redis.exceptions import TimeoutError as RedisTimeoutError

    OUTAGES: tuple[type[BaseException], ...] = (RedisConnectionError, RedisTimeoutError)
except ImportError:  # pragma: no cover
    OUTAGES = ()


@dataclass(frozen=True)
class Decision:
    action: str  # ack | retry | dead_letter | requeue
    outcome: str
    reason: str | None = None
    attempt: int = 1


def previous_rejections(headers: dict[str, Any] | None, queue: str) -> int:
    deaths = (headers or {}).get("x-death") or []
    return sum(
        int(death.get("count", 0))
        for death in deaths
        if str(death.get("queue")) == queue and str(death.get("reason")) == "rejected"
    )


def decide(
    body: bytes,
    headers: dict[str, Any] | None,
    queue: str,
    store: DemandStore,
    max_attempts: int,
) -> Decision:
    attempt = previous_rejections(headers, queue) + 1
    try:
        payload = json.loads(body.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError):
        return Decision("dead_letter", "failed", "MALFORMED_JSON", attempt)
    try:
        return Decision("ack", apply_rental_event(payload, store), None, attempt)
    except PermanentEventError as error:
        return Decision("dead_letter", "failed", error.reason, attempt)
    except OUTAGES:
        return Decision("requeue", "failed", "DEPENDENCY_UNAVAILABLE", attempt)
    except Exception as error:  # classified as transient
        if attempt >= max_attempts:
            return Decision("dead_letter", "failed", "MAX_ATTEMPTS_EXCEEDED", attempt)
        return Decision("retry", "failed", type(error).__name__, attempt)


class RentalEventsConsumer(threading.Thread):
    def __init__(self, settings: Any, store: DemandStore) -> None:
        super().__init__(name="rental-events-consumer", daemon=True)
        self.settings = settings
        self.store = store
        self.stopping = threading.Event()
        self.processed: dict[str, int] = {}

    def run(self) -> None:  # pragma: no cover - exercised by the Compose integration test
        import pika

        credentials = pika.PlainCredentials(
            self.settings.rabbitmq_username, self.settings.rabbitmq_password
        )
        parameters = pika.ConnectionParameters(
            host=self.settings.rabbitmq_host,
            port=self.settings.rabbitmq_port,
            credentials=credentials,
            heartbeat=30,
            connection_attempts=1,
        )
        while not self.stopping.is_set():
            try:
                connection = pika.BlockingConnection(parameters)
                channel = connection.channel()
                channel.confirm_delivery()
                channel.basic_qos(prefetch_count=self.settings.prefetch)
                channel.basic_consume(self.settings.events_queue, self.on_message)
                logger.info("Consuming %s", self.settings.events_queue)
                channel.start_consuming()
            except Exception as error:  # reconnect with a pause
                logger.warning("RabbitMQ consumer disconnected: %s; retrying in 5 s", error)
                time.sleep(5)

    def on_message(self, channel: Any, method: Any, properties: Any, body: bytes) -> None:
        queue = self.settings.events_queue
        decision = decide(body, properties.headers, queue, self.store, self.settings.max_attempts)
        self.processed[decision.outcome] = self.processed.get(decision.outcome, 0) + 1
        tag = method.delivery_tag
        if decision.action == "ack":
            channel.basic_ack(tag)
            logger.info(
                "RentalConfirmed %s -> %s [corr=%s]",
                properties.message_id,
                decision.outcome,
                properties.correlation_id,
            )
        elif decision.action == "requeue":
            logger.warning("Redis unavailable, delivery requeued")
            time.sleep(2)
            channel.basic_nack(tag, requeue=True)
        elif decision.action == "retry":
            logger.warning("Attempt %s failed (%s), retry queue", decision.attempt, decision.reason)
            channel.basic_reject(tag, requeue=False)
        else:
            self.dead_letter(channel, method, properties, body, decision)

    def dead_letter(
        self, channel: Any, method: Any, properties: Any, body: bytes, decision: Decision
    ) -> None:
        import pika

        headers = {
            "x-original-queue": self.settings.events_queue,
            "x-consumer": "pricing-service",
            "x-failure-reason": decision.reason,
            "x-attempts": decision.attempt,
            "x-failed-at": datetime.now(UTC).isoformat(),
        }
        try:
            channel.basic_publish(
                exchange=self.settings.dead_letter_exchange,
                routing_key=self.settings.events_queue,
                body=body,
                properties=pika.BasicProperties(
                    content_type=properties.content_type,
                    delivery_mode=2,
                    message_id=properties.message_id,
                    correlation_id=properties.correlation_id,
                    type=properties.type,
                    headers=headers,
                ),
                mandatory=True,
            )
        except Exception as error:  # never ack an unsaved message
            logger.error("Dead-letter publication failed (%s), retry queue", error)
            channel.basic_reject(method.delivery_tag, requeue=False)
            return
        channel.basic_ack(method.delivery_tag)
        logger.error("Message %s dead-lettered: %s", properties.message_id, decision.reason)
