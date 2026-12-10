#!/usr/bin/env python3
"""Black-box checks of the event path across the three microservices.

car-rental-service --(outbox + RabbitMQ)--> insurance-service (offer + rental_views)
                                        \\--> pricing-service (Redis demand ranking)
"""

from __future__ import annotations

import base64
import json
import os
import time
import unittest
import uuid
from collections.abc import Callable
from typing import Any
from urllib.error import HTTPError
from urllib.request import Request, urlopen

RENTAL = "http://localhost:8080"
INSURANCE = "http://localhost:8081"
PRICING = "http://localhost:8000"
RABBITMQ_API = "http://localhost:15672/api"
ADMIN = {"X-Admin-Token": os.getenv("ADMIN_TOKEN", "local-dev-only")}
CARS = ("ABC123", "XYZ789", "DEF456")


def call(
    method: str, url: str, body: Any = None, headers: dict[str, str] | None = None
) -> tuple[int, Any, dict[str, str]]:
    data = json.dumps(body).encode() if body is not None else None
    request = Request(url, data=data, method=method, headers={"Content-Type": "application/json"})
    for name, value in (headers or {}).items():
        request.add_header(name, value)
    try:
        with urlopen(request, timeout=10) as response:
            raw = response.read()
            return response.status, json.loads(raw) if raw else None, dict(response.headers)
    except HTTPError as error:
        raw = error.read()
        return error.code, json.loads(raw) if raw else None, dict(error.headers)


def eventually(check: Callable[[], Any], timeout: float = 45, message: str = "") -> Any:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        result = check()
        if result:
            return result
        time.sleep(1)
    raise AssertionError(f"Condition not reached in {timeout}s: {message}")


def free_car() -> str:
    _, cars, _ = call("GET", f"{RENTAL}/cars")
    for car in cars:
        if car["plate"] in CARS and not car["rented"]:
            return car["plate"]
    raise AssertionError("No free car: return the active rentals first")


def rabbit_admin(method: str, path: str, body: Any = None) -> tuple[int, Any]:
    user = os.getenv("RABBITMQ_ADMIN_USER", "ops-admin")
    password = os.getenv("RABBITMQ_ADMIN_PASSWORD", "ops-admin-dev")
    token = base64.b64encode(f"{user}:{password}".encode()).decode()
    status, payload, _ = call(
        method, RABBITMQ_API + path, body, {"Authorization": f"Basic {token}"}
    )
    return status, payload


class EventFlowTest(unittest.TestCase):
    def test_rental_reaches_insurance_projection_and_pricing(self) -> None:
        correlation = f"it-{uuid.uuid4()}"
        status, rental, headers = call(
            "POST",
            f"{RENTAL}/rentals",
            {
                "customerId": "CUST-IT",
                "plateNumber": free_car(),
                "days": 2,
                "options": ["ADDITIONAL_DRIVER"],
            },
            {"X-Correlation-Id": correlation},
        )
        self.assertEqual(201, status, rental)
        self.assertEqual(correlation, headers.get("X-Correlation-Id"))
        rental_id = rental["rentalId"]
        try:
            offer = eventually(
                lambda: (lambda r: r[1] if r[0] == 200 else None)(
                    call("GET", f"{INSURANCE}/insurance/offers/{rental_id}")
                ),
                message="insurance offer",
            )
            self.assertEqual("PROPOSED", offer["status"])
            self.assertEqual(2, offer["sourceEventVersion"], "insurance is bound to V2")
            self.assertIn("ADDITIONAL_DRIVER", offer["options"])

            status, accepted, _ = call("POST", f"{INSURANCE}/insurance/offers/{rental_id}/accept")
            self.assertEqual(200, status)
            self.assertEqual("ACCEPTED", accepted["status"])
            _, again, _ = call("POST", f"{INSURANCE}/insurance/offers/{rental_id}/accept")
            self.assertEqual(
                accepted["acceptedAt"], again["acceptedAt"], "acceptance is idempotent"
            )

            view = eventually(
                lambda: (
                    lambda r: (
                        r[1]
                        if r[0] == 200
                        and r[1]["insuranceStatus"] == "ACCEPTED"
                        and r[1]["rentalStatus"] == "CONFIRMED"
                        else None
                    )
                )(call("GET", f"{INSURANCE}/rental-views/{rental_id}")),
                message="rental view converged",
            )
            self.assertEqual("COMPLETE", view["completeness"])
            self.assertEqual(3, view["appliedEvents"], "V1 rental + proposed + accepted")

            category = rental["vehicle"]["category"]
            demand = eventually(
                lambda: [
                    row
                    for row in call("GET", f"{PRICING}/stats/demand")[1]["ranking"]
                    if row["category"] == category
                ],
                message="pricing demand ranking",
            )
            self.assertGreaterEqual(demand[0]["rentals"], 1)
        finally:
            call("POST", f"{RENTAL}/rentals/{rental_id}/return")

    def test_duplicate_business_identifier_is_rejected(self) -> None:
        rental_id = f"RENT-IT-{uuid.uuid4().hex[:8].upper()}"
        body = {
            "rentalId": rental_id,
            "customerId": "CUST-IT",
            "plateNumber": free_car(),
            "days": 1,
        }
        status, _, _ = call("POST", f"{RENTAL}/rentals", body)
        try:
            self.assertEqual(201, status)
            status, error, _ = call("POST", f"{RENTAL}/rentals", body | {"plateNumber": free_car()})
            self.assertEqual(409, status)
            self.assertIn("business identifier", error["error"])
        finally:
            call("POST", f"{RENTAL}/rentals/{rental_id}/return")

    def test_operator_endpoints_require_the_token(self) -> None:
        self.assertEqual(401, call("GET", f"{RENTAL}/admin/outbox")[0])
        status, outbox, _ = call("GET", f"{RENTAL}/admin/outbox", headers=ADMIN)
        self.assertEqual(200, status)
        self.assertEqual("rabbitmq", outbox["transport"])
        self.assertEqual(401, call("GET", f"{INSURANCE}/admin/dead-letters/insurance")[0])

    def test_poison_message_is_dead_lettered_not_retried_forever(self) -> None:
        queue = "insurance-service.rental-events"
        marker = f"poison-{uuid.uuid4()}"
        rabbit_admin("DELETE", f"/queues/%2F/{queue}.dlq/contents")
        status, routed = rabbit_admin(
            "POST",
            "/exchanges/%2F/amq.default/publish",
            {
                "properties": {"message_id": marker, "delivery_mode": 2},
                "routing_key": queue,
                "payload": "{not json",
                "payload_encoding": "string",
            },
        )
        self.assertEqual(200, status)
        self.assertTrue(routed["routed"])
        items = eventually(
            lambda: [
                item
                for item in call("GET", f"{INSURANCE}/admin/dead-letters/insurance", headers=ADMIN)[
                    1
                ]["items"]
                if item["messageId"] == marker
            ],
            message="dead letter",
        )
        self.assertEqual("MALFORMED_JSON", items[0]["x-failure-reason"])
        rabbit_admin("DELETE", f"/queues/%2F/{queue}.dlq/contents")


if __name__ == "__main__":
    unittest.main(verbosity=2)
