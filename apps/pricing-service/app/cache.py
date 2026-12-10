"""Redis features of the pricing service (NoSQL Lab 08).

- String + TTL: quote cache ``pricing:v1:quote:{category}:{days}``;
- String counter: ``pricing:v1:quotes:total`` (INCR);
- Hash: ``pricing:v1:quotes:by-category`` (HINCRBY).

Redis is an optimisation, never a dependency: every Redis error is logged and
the quote is computed normally, so pricing keeps answering when Redis is down.
The ``v1`` namespace is the invalidation strategy: a tariff change bumps it.
"""

from __future__ import annotations

import json
import logging
from typing import Any, Protocol

logger = logging.getLogger(__name__)

PREFIX = "pricing:v1"
TOTAL_KEY = f"{PREFIX}:quotes:total"
BY_CATEGORY_KEY = f"{PREFIX}:quotes:by-category"


class RedisLike(Protocol):
    def get(self, name: str) -> Any: ...
    def set(self, name: str, value: str, ex: int | None = None) -> Any: ...
    def incr(self, name: str) -> Any: ...
    def hincrby(self, name: str, key: str, amount: int = 1) -> Any: ...
    def hgetall(self, name: str) -> Any: ...


def quote_key(category: str, days: int) -> str:
    return f"{PREFIX}:quote:{category}:{days}"


class QuoteCache:
    def __init__(self, client: RedisLike | None, ttl_seconds: int = 300) -> None:
        self.client = client
        self.ttl_seconds = ttl_seconds

    @property
    def enabled(self) -> bool:
        return self.client is not None

    def get(self, category: str, days: int) -> dict[str, Any] | None:
        if self.client is None:
            return None
        try:
            cached = self.client.get(quote_key(category, days))
        except Exception as error:  # any Redis failure degrades to a miss
            logger.warning("Quote cache unavailable on read: %s", error)
            return None
        return json.loads(cached) if cached else None

    def put(self, quote: dict[str, Any]) -> None:
        if self.client is None:
            return
        try:
            self.client.set(
                quote_key(quote["category"], quote["days"]),
                json.dumps(quote),
                ex=self.ttl_seconds,
            )
        except Exception as error:
            logger.warning("Quote cache unavailable on write: %s", error)

    def count(self, category: str) -> None:
        if self.client is None:
            return
        try:
            self.client.incr(TOTAL_KEY)
            self.client.hincrby(BY_CATEGORY_KEY, category, 1)
        except Exception as error:
            logger.warning("Quote counters unavailable: %s", error)

    def statistics(self) -> dict[str, Any]:
        if self.client is None:
            return {"redis": "disabled", "total": None, "byCategory": {}}
        try:
            total = self.client.get(TOTAL_KEY)
            by_category = self.client.hgetall(BY_CATEGORY_KEY)
        except Exception as error:
            return {"redis": f"unavailable: {error}", "total": None, "byCategory": {}}
        return {
            "redis": "up",
            "total": int(total or 0),
            "byCategory": {key: int(value) for key, value in sorted(by_category.items())},
        }
