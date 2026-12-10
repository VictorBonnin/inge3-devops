import json
from pathlib import Path

import pytest

from app.consumer import decide, previous_rejections
from app.demand import PermanentEventError, apply_rental_event, extract_demand
from tests.fakes import FakeDemandStore

CONTRACTS = Path(__file__).resolve().parents[3] / "contracts" / "events" / "rental-confirmed"
QUEUE = "pricing-service.rental-events"


def example(version: int) -> dict:
    path = CONTRACTS / f"v{version}" / "examples" / "rental-confirmed.json"
    return json.loads(path.read_text(encoding="utf-8"))


@pytest.mark.parametrize("version", [1, 2])
def test_both_published_versions_are_understood(version: int) -> None:
    assert extract_demand(example(version)) == (
        "0f8d7a52-6a43-4f53-9a8e-1d2f3c4b5a60",
        "economy",
        3,
    )


def test_same_fact_counts_once_even_across_versions() -> None:
    store = FakeDemandStore()

    assert apply_rental_event(example(1), store) == "applied"
    assert apply_rental_event(example(2), store) == "duplicate"
    assert store.ranking == {"economy": 1}


@pytest.mark.parametrize(
    ("change", "reason"),
    [
        ({"eventVersion": 3}, "UNSUPPORTED_CONTRACT"),
        ({"eventId": "42"}, "INVALID_ENVELOPE"),
        ({"days": 0}, "INVALID_PAYLOAD"),
        ({"carCategory": "utility"}, "INVALID_PAYLOAD"),
    ],
)
def test_invalid_events_are_permanent_failures(change: dict, reason: str) -> None:
    payload = example(1) | change

    with pytest.raises(PermanentEventError) as error:
        extract_demand(payload)
    assert error.value.reason == reason


def test_attempts_come_from_the_x_death_header() -> None:
    headers = {
        "x-death": [
            {"queue": QUEUE + ".retry", "reason": "expired", "count": 2},
            {"queue": QUEUE, "reason": "rejected", "count": 2},
        ]
    }

    assert previous_rejections(headers, QUEUE) == 2
    assert previous_rejections(None, QUEUE) == 0


def test_decision_success_and_duplicate_are_acknowledged() -> None:
    store = FakeDemandStore()
    body = json.dumps(example(2)).encode()

    assert decide(body, None, QUEUE, store, 4).outcome == "applied"
    duplicate = decide(body, None, QUEUE, store, 4)
    assert (duplicate.action, duplicate.outcome) == ("ack", "duplicate")


def test_decision_malformed_json_goes_to_dead_letter() -> None:
    decision = decide(b"{not json", None, QUEUE, FakeDemandStore(), 4)

    assert (decision.action, decision.reason) == ("dead_letter", "MALFORMED_JSON")


def test_decision_transient_error_is_retried_then_dead_lettered() -> None:
    store = FakeDemandStore(error=RuntimeError("boom"))
    body = json.dumps(example(1)).encode()
    headers = {"x-death": [{"queue": QUEUE, "reason": "rejected", "count": 3}]}

    assert decide(body, None, QUEUE, store, 4).action == "retry"
    last = decide(body, headers, QUEUE, store, 4)
    assert (last.action, last.reason, last.attempt) == ("dead_letter", "MAX_ATTEMPTS_EXCEEDED", 4)


def test_decision_redis_outage_is_requeued_without_using_an_attempt() -> None:
    from redis.exceptions import ConnectionError as RedisConnectionError

    store = FakeDemandStore(error=RedisConnectionError("down"))

    decision = decide(json.dumps(example(1)).encode(), None, QUEUE, store, 4)

    assert (decision.action, decision.reason) == ("requeue", "DEPENDENCY_UNAVAILABLE")
