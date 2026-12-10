"""Runtime configuration read from environment variables."""

from __future__ import annotations

import os
from dataclasses import dataclass


def _flag(name: str, default: bool = False) -> bool:
    return os.getenv(name, str(default)).strip().lower() in {"1", "true", "yes", "on"}


@dataclass(frozen=True)
class Settings:
    redis_url: str | None
    quote_cache_ttl_seconds: int
    events_enabled: bool
    rabbitmq_host: str
    rabbitmq_port: int
    rabbitmq_username: str
    rabbitmq_password: str
    events_queue: str
    dead_letter_exchange: str
    max_attempts: int
    prefetch: int
    dedup_ttl_seconds: int

    @classmethod
    def from_env(cls) -> Settings:
        return cls(
            redis_url=os.getenv("REDIS_URL") or None,
            quote_cache_ttl_seconds=int(os.getenv("QUOTE_CACHE_TTL_SECONDS", "300")),
            events_enabled=_flag("EVENTS_ENABLED"),
            rabbitmq_host=os.getenv("RABBITMQ_HOST", "localhost"),
            rabbitmq_port=int(os.getenv("RABBITMQ_PORT", "5672")),
            rabbitmq_username=os.getenv("RABBITMQ_USERNAME", "pricing-service"),
            rabbitmq_password=os.getenv("RABBITMQ_PASSWORD", "pricing-dev"),
            events_queue=os.getenv("EVENTS_QUEUE", "pricing-service.rental-events"),
            dead_letter_exchange=os.getenv("EVENTS_DEAD_LETTER_EXCHANGE", "events.dead-letter"),
            max_attempts=int(os.getenv("EVENTS_MAX_ATTEMPTS", "4")),
            prefetch=int(os.getenv("EVENTS_PREFETCH", "10")),
            dedup_ttl_seconds=int(os.getenv("EVENTS_DEDUP_TTL_SECONDS", str(7 * 24 * 3600))),
        )
