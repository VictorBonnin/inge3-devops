"""Demand analytics fed by RentalConfirmed events (EDA Lab 04 new subscriber).

The subscriber was added without any change to car-rental-service: a new
queue bound to ``rental.confirmed.v2`` is enough. Each event is applied once
per ``eventId`` thanks to a Lua script that combines the idempotence marker
(``SET NX EX``) and the business effect (``ZINCRBY``) in one atomic step.
"""

from __future__ import annotations

import uuid
from typing import Any, Protocol

PREFIX = "pricing:v1"
DEMAND_RENTALS_KEY = f"{PREFIX}:demand:rentals"
DEMAND_DAYS_KEY = f"{PREFIX}:demand:days"

RECORD_RENTAL_SCRIPT = """
if redis.call('SET', KEYS[1], '1', 'NX', 'EX', tonumber(ARGV[3])) then
  redis.call('ZINCRBY', KEYS[2], 1, ARGV[1])
  redis.call('ZINCRBY', KEYS[3], tonumber(ARGV[2]), ARGV[1])
  return 1
end
return 0
"""

CATEGORIES = {"economy", "standard", "premium"}


class PermanentEventError(Exception):
    """The message can never be processed: it goes to the dead-letter queue."""

    def __init__(self, reason: str, message: str) -> None:
        super().__init__(message)
        self.reason = reason


class DemandStore(Protocol):
    def record_rental(self, event_id: str, category: str, days: int) -> bool: ...


class RedisDemandStore:
    def __init__(self, client: Any, dedup_ttl_seconds: int) -> None:
        self.client = client
        self.dedup_ttl_seconds = dedup_ttl_seconds
        self.script = client.register_script(RECORD_RENTAL_SCRIPT)

    def record_rental(self, event_id: str, category: str, days: int) -> bool:
        keys = [f"{PREFIX}:processed:{event_id}", DEMAND_RENTALS_KEY, DEMAND_DAYS_KEY]
        return bool(self.script(keys=keys, args=[category, days, self.dedup_ttl_seconds]))

    def ranking(self) -> list[dict[str, Any]]:
        rentals = self.client.zrevrange(DEMAND_RENTALS_KEY, 0, -1, withscores=True)
        days = dict(self.client.zrange(DEMAND_DAYS_KEY, 0, -1, withscores=True))
        return [
            {"category": category, "rentals": int(score), "days": int(days.get(category, 0))}
            for category, score in rentals
        ]


def extract_demand(payload: Any) -> tuple[str, str, int]:
    """Read (eventId, category, days) from RentalConfirmed V1 or V2."""
    if not isinstance(payload, dict):
        raise PermanentEventError("MALFORMED_JSON", "An event must be a JSON object")
    event_type, version = payload.get("eventType"), payload.get("eventVersion")
    if event_type != "RentalConfirmed" or version not in (1, 2):
        raise PermanentEventError("UNSUPPORTED_CONTRACT", f"{event_type} v{version}")
    event_id = payload.get("eventId")
    try:
        uuid.UUID(str(event_id))
    except ValueError as error:
        raise PermanentEventError("INVALID_ENVELOPE", "eventId is not a UUID") from error
    if version == 1:
        category, days = payload.get("carCategory"), payload.get("days")
    else:
        category = (payload.get("vehicle") or {}).get("category")
        days = (payload.get("period") or {}).get("days")
    if category not in CATEGORIES or not isinstance(days, int) or days < 1:
        raise PermanentEventError("INVALID_PAYLOAD", "category or days is invalid")
    return str(event_id), category, days


def apply_rental_event(payload: Any, store: DemandStore) -> str:
    event_id, category, days = extract_demand(payload)
    return "applied" if store.record_rental(event_id, category, days) else "duplicate"
