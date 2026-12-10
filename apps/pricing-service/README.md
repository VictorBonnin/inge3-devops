# Pricing Service

Service Python/FastAPI fournissant un calcul de tarif déterministe. Le service
Java l'appelle par HTTP (appel synchrone : le client attend le prix).

Fonctionnalités NoSQL/EDA ajoutées (toutes optionnelles, le calcul ne dépend
jamais de Redis ni de RabbitMQ) :

- cache des devis dans Redis (String + TTL, en-tête `X-Cache: HIT|MISS`) ;
- compteurs `INCR` / `HINCRBY` (`GET /stats/quotes`) ;
- abonné RabbitMQ `pricing-service.rental-events` : classement de la demande
  par catégorie dans un Sorted Set, idempotent par `eventId` grâce à un script
  Lua `SET NX EX` + `ZINCRBY` (`GET /stats/demand`).

Variables : `REDIS_URL`, `QUOTE_CACHE_TTL_SECONDS`, `EVENTS_ENABLED`,
`RABBITMQ_HOST`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, `EVENTS_MAX_ATTEMPTS`.

## Installation locale

```bash
python -m venv .venv
python -m pip install -r requirements-dev.txt
python -m pytest
```

## Qualité

```bash
python -m ruff check app tests
python -m ruff format --check app tests
```

## Lancement

```bash
uvicorn app.main:app --reload --port 8000
```

Endpoints disponibles :

- `GET /health`
- `POST /quotes`
- `GET /stats/quotes`, `GET /stats/demand`
- `GET /docs` pour l'interface OpenAPI

Exemple :

```bash
curl -X POST http://localhost:8000/quotes \
  -H "Content-Type: application/json" \
  -d '{"category":"standard","days":3}'
```
