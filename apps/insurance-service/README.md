# Insurance Service

Service Spring Boot (Java 17) qui réagit au fait `RentalConfirmed` publié par
`car-rental-service`.

- **Agrégat `insurance_offers`** (MongoDB `insurance`) : une offre par location,
  idempotente par `source_event_id`, acceptation `PROPOSED → ACCEPTED` atomique.
- **Outbox** : `InsuranceOfferProposed` et `InsuranceOfferAccepted` sont publiés
  sur l'exchange `insurance.events` après commit.
- **Projection CQRS `rental_views`** (module `query`) : vue location + assurance
  alimentée uniquement par les faits publiés, avec archive `projection_events`
  et reconstruction atomique.
- **Transports** : RabbitMQ (ack manuel, retry TTL, DLQ) ou Redis Lists
  (`ready`/`processing`/`dead-letter`), selon `EVENTS_TRANSPORT`.

## Tests

```bash
./gradlew test checkstyleMain checkstyleTest
```

Les tests de contrat lisent `../../contracts` (propriété système `contracts.dir`).

## Endpoints

| Méthode | Chemin | Rôle |
|---|---|---|
| GET | `/insurance/offers/{rentalId}` | Offre (404 tant que le fait n'est pas traité) |
| POST | `/insurance/offers/{rentalId}/accept` | Acceptation idempotente |
| GET | `/rental-views/{rentalId}` | Vue consolidée (`PARTIAL` / `COMPLETE`) |
| GET | `/admin/dead-letters/{insurance\|rental-query}` | Inspection non destructive (en-tête `X-Admin-Token`) |
| POST | `/admin/dead-letters/{consumer}/replay?limit=N` | Rejeu confirmé |
| POST | `/admin/rental-views/rebuild` | Reconstruction depuis l'archive |
| GET | `/health`, `/actuator/health`, `/actuator/prometheus` | Sondes et métriques |

## Configuration principale

| Variable | Défaut | Rôle |
|---|---|---|
| `MONGODB_URI` | `mongodb://localhost:27017/insurance?replicaSet=rs0…` | Base (replica set requis) |
| `EVENTS_TRANSPORT` | `none` | `rabbitmq`, `redis-lists` ou `none` |
| `EVENTS_MAX_ATTEMPTS` | `4` | Tentatives avant DLQ |
| `EVENTS_PREFETCH` | `10` | Prefetch RabbitMQ |
| `RABBITMQ_USERNAME` / `RABBITMQ_PASSWORD` | `insurance-service` / `insurance-dev` | Identité dédiée |
| `ADMIN_TOKEN` | vide (API d'exploitation désactivée) | Jeton `X-Admin-Token` |
| `FAILURE_INJECTION_TRANSIENT_PREFIX` / `…_PERSISTENT_PREFIX` | vide | Pannes pédagogiques (`RENT-FLAKY-`, `RENT-POISON-` dans Compose) |
