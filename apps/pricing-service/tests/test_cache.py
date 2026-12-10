import json

from app.cache import BY_CATEGORY_KEY, QuoteCache, quote_key
from tests.fakes import FakeRedis

QUOTE = {"category": "economy", "days": 3, "daily_rate": 40.0, "total": 120.0, "currency": "EUR"}


def test_quote_is_cached_with_a_ttl() -> None:
    redis = FakeRedis()
    cache = QuoteCache(redis, ttl_seconds=300)

    assert cache.get("economy", 3) is None
    cache.put(QUOTE)

    assert json.loads(redis.values[quote_key("economy", 3)]) == QUOTE
    assert redis.ttls[quote_key("economy", 3)] == 300
    assert cache.get("economy", 3) == QUOTE


def test_counters_use_a_string_and_a_hash() -> None:
    redis = FakeRedis()
    cache = QuoteCache(redis)

    cache.count("economy")
    cache.count("economy")
    cache.count("premium")

    assert cache.statistics() == {
        "redis": "up",
        "total": 3,
        "byCategory": {"economy": 2, "premium": 1},
    }
    assert redis.hashes[BY_CATEGORY_KEY] == {"economy": 2, "premium": 1}


def test_redis_outage_degrades_to_a_cache_miss() -> None:
    cache = QuoteCache(FakeRedis(failing=True))

    assert cache.get("economy", 3) is None
    cache.put(QUOTE)
    cache.count("economy")
    assert cache.statistics()["redis"].startswith("unavailable")


def test_disabled_cache_is_transparent() -> None:
    cache = QuoteCache(None)

    assert not cache.enabled
    assert cache.get("economy", 3) is None
    assert cache.statistics()["redis"] == "disabled"
