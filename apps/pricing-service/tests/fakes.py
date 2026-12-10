"""In-memory stand-ins for Redis used by the unit tests."""

from __future__ import annotations

from typing import Any


class FakeRedis:
    def __init__(self, failing: bool = False) -> None:
        self.values: dict[str, Any] = {}
        self.ttls: dict[str, int | None] = {}
        self.hashes: dict[str, dict[str, int]] = {}
        self.failing = failing

    def _check(self) -> None:
        if self.failing:
            raise ConnectionError("redis down")

    def get(self, name: str) -> Any:
        self._check()
        return self.values.get(name)

    def set(self, name: str, value: str, ex: int | None = None) -> bool:
        self._check()
        self.values[name] = value
        self.ttls[name] = ex
        return True

    def incr(self, name: str) -> int:
        self._check()
        self.values[name] = str(int(self.values.get(name, 0)) + 1)
        return int(self.values[name])

    def hincrby(self, name: str, key: str, amount: int = 1) -> int:
        self._check()
        table = self.hashes.setdefault(name, {})
        table[key] = table.get(key, 0) + amount
        return table[key]

    def hgetall(self, name: str) -> dict[str, str]:
        self._check()
        return {key: str(value) for key, value in self.hashes.get(name, {}).items()}


class FakeDemandStore:
    def __init__(self, error: Exception | None = None) -> None:
        self.seen: set[str] = set()
        self.ranking: dict[str, int] = {}
        self.error = error

    def record_rental(self, event_id: str, category: str, days: int) -> bool:
        if self.error is not None:
            raise self.error
        if event_id in self.seen:
            return False
        self.seen.add(event_id)
        self.ranking[category] = self.ranking.get(category, 0) + 1
        return True
