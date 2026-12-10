from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_health_endpoint() -> None:
    response = client.get("/health")

    assert response.status_code == 200
    assert response.json() == {"status": "UP"}


def test_creates_a_quote() -> None:
    response = client.post("/quotes", json={"category": "economy", "days": 4})

    assert response.status_code == 200
    assert response.json() == {
        "category": "economy",
        "days": 4,
        "daily_rate": 40.0,
        "total": 160.0,
        "currency": "EUR",
    }


def test_rejects_an_unknown_category() -> None:
    response = client.post("/quotes", json={"category": "utility", "days": 1})

    assert response.status_code == 422
    assert "Unknown vehicle category" in response.json()["detail"]


def test_rejects_a_zero_day_quote() -> None:
    response = client.post("/quotes", json={"category": "economy", "days": 0})

    assert response.status_code == 422


def test_quote_reports_its_cache_status() -> None:
    response = client.post("/quotes", json={"category": "premium", "days": 2})

    assert response.status_code == 200
    assert response.headers["X-Cache"] in {"DISABLED", "MISS", "HIT"}


def test_cached_quote_is_served_from_redis(monkeypatch) -> None:
    from app import main
    from app.cache import QuoteCache
    from tests.fakes import FakeRedis

    monkeypatch.setattr(main, "cache", QuoteCache(FakeRedis()))

    first = client.post("/quotes", json={"category": "standard", "days": 2})
    second = client.post("/quotes", json={"category": " Standard ", "days": 2})

    assert first.headers["X-Cache"] == "MISS"
    assert second.headers["X-Cache"] == "HIT"
    assert second.json() == first.json()
    assert client.get("/stats/quotes").json()["byCategory"] == {"standard": 2}


def test_correlation_id_is_echoed() -> None:
    response = client.get("/health", headers={"X-Correlation-Id": "corr-9"})

    assert response.headers["X-Correlation-Id"] == "corr-9"


def test_statistics_without_redis() -> None:
    assert client.get("/stats/demand").json()["redis"] in {"disabled", "up"}
