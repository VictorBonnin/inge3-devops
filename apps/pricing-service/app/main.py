import logging
import uuid
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from dataclasses import asdict
from typing import Any

from fastapi import FastAPI, HTTPException, Request, Response
from pydantic import BaseModel, Field

from app.cache import QuoteCache
from app.pricing import calculate_quote
from app.settings import Settings

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
logger = logging.getLogger("pricing")

settings = Settings.from_env()


def _redis_client() -> Any:
    if not settings.redis_url:
        return None
    import redis

    return redis.Redis.from_url(
        settings.redis_url,
        decode_responses=True,
        socket_timeout=0.5,
        socket_connect_timeout=0.5,
    )


redis_client = _redis_client()
cache = QuoteCache(redis_client, settings.quote_cache_ttl_seconds)
consumer: Any = None


@asynccontextmanager
async def lifespan(_: FastAPI) -> AsyncIterator[None]:
    global consumer
    if settings.events_enabled and redis_client is not None:
        from app.consumer import RentalEventsConsumer
        from app.demand import RedisDemandStore

        consumer = RentalEventsConsumer(
            settings, RedisDemandStore(redis_client, settings.dedup_ttl_seconds)
        )
        consumer.start()
    yield
    if consumer is not None:
        consumer.stopping.set()


app = FastAPI(
    title="Rental Pricing Service",
    version="0.2.0",
    description="Standalone pricing service used by the DevOps course.",
    lifespan=lifespan,
)


@app.middleware("http")
async def correlation_id(request: Request, call_next: Any) -> Response:
    value = request.headers.get("X-Correlation-Id") or str(uuid.uuid4())
    response = await call_next(request)
    response.headers["X-Correlation-Id"] = value
    if request.url.path != "/health":
        logger.info(
            "%s %s -> %s [corr=%s]", request.method, request.url.path, response.status_code, value
        )
    return response


class QuoteRequest(BaseModel):
    category: str = Field(min_length=1)
    days: int = Field(ge=1)


class QuoteResponse(BaseModel):
    category: str
    days: int
    daily_rate: float
    total: float
    currency: str


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "UP"}


@app.post("/quotes", response_model=QuoteResponse)
def create_quote(request: QuoteRequest, response: Response) -> dict[str, object]:
    category = request.category.strip().lower()
    cached = cache.get(category, request.days)
    if cached is not None:
        response.headers["X-Cache"] = "HIT"
        cache.count(category)
        return cached
    try:
        quote = asdict(calculate_quote(request.category, request.days))
    except ValueError as error:
        raise HTTPException(status_code=422, detail=str(error)) from error
    cache.put(quote)
    cache.count(quote["category"])
    response.headers["X-Cache"] = "MISS" if cache.enabled else "DISABLED"
    return quote


@app.get("/stats/quotes")
def quote_statistics() -> dict[str, Any]:
    return cache.statistics()


@app.get("/stats/demand")
def demand_statistics() -> dict[str, Any]:
    if redis_client is None:
        return {"redis": "disabled", "ranking": []}
    from app.demand import RedisDemandStore

    try:
        ranking = RedisDemandStore(redis_client, settings.dedup_ttl_seconds).ranking()
    except Exception as error:
        return {"redis": f"unavailable: {error}", "ranking": []}
    return {
        "redis": "up",
        "consumer": "running" if consumer is not None and consumer.is_alive() else "stopped",
        "processed": dict(consumer.processed) if consumer is not None else {},
        "ranking": ranking,
    }
