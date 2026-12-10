# Rental DevOps — projet EDA et NoSQL

Ce monorepo part du checkpoint 03 du cours DevOps (`charroux/rental`). Il y
ajoute les labs du cours **Event-Driven Architecture** et les fonctionnalités du
cours **NoSQL** : trois microservices qui collaborent par des faits publiés,
avec MongoDB, Redis et RabbitMQ.

Les rendus des labs (un fichier Quarto par lab) sont dans [`rendus/`](rendus/index.qmd).

## Architecture

| Service | Technologie | Port | Responsabilité | Stockage |
|---|---|---:|---|---|
| `car-rental-service` | Java 17, Spring Boot 3.4, Gradle | 8080 | Catalogue, réservations, producteur de `RentalConfirmed` (outbox) | MongoDB `rental` |
| `insurance-service` | Java 17, Spring Boot 3.4, Gradle | 8081 | Offres d'assurance (agrégat), projection CQRS `rental_views`, DLQ et rejeu | MongoDB `insurance` |
| `pricing-service` | Python 3.12, FastAPI | 8000 | Tarifs (appel synchrone), cache Redis, classement de la demande (abonné RabbitMQ) | Redis |

| Infrastructure | Rôle |
|---|---|
| MongoDB 8 (replica set `rs0`) | Agrégats, outbox transactionnel, projection |
| RabbitMQ 4.1 | Courtier cible : exchanges `topic`, files durables, retry TTL, DLQ (`infra/rabbitmq/`) |
| Redis 7.2 | Cache, compteurs, Sorted Set, transport de référence par Redis Lists |
| Prometheus (profil `observability`) | Métriques et règles d'alerte (`infra/observability/`) |

```text
client ─HTTP─▶ car-rental ─HTTP (synchrone)─▶ pricing ─▶ Redis
                  │ transaction MongoDB {rental + outbox}
                  ▼ relais (confirm)
            RabbitMQ rental.events ──▶ insurance-service.rental-events ─▶ insurance (offre)
                                  ├──▶ rental-query.events ◀── insurance.events (offre proposée/acceptée)
                                  └──▶ pricing-service.rental-events ─▶ pricing (demande)
```

Les contrats d'événements versionnés (JSON Schema) sont dans
[`contracts/events`](contracts/events) : `RentalConfirmed` V1 et V2,
`InsuranceOfferProposed` V1 et `InsuranceOfferAccepted` V1.

## Prérequis

- Git ;
- Docker avec Docker Compose ;
- Python 3.12 ;
- JDK 17 ou 21 pour lancer Gradle sur le poste. Gradle 8.14 ne s'exécute pas
  sur un JDK 25 : sans JDK 17/21, définir `COURSE_GRADLE_DOCKER=1` pour
  exécuter Gradle dans l'image `gradle:8.14-jdk17` épinglée.

```bash
python scripts/course.py prerequisites
```

## Vérification locale

```bash
cd apps/pricing-service && python -m venv .venv && . .venv/bin/activate   # PowerShell : .venv\Scripts\Activate.ps1
python -m pip install -r requirements-dev.txt && cd ../..
python scripts/course.py verify                 # tests + lint des 3 services + politique supply chain
COURSE_GRADLE_DOCKER=1 python scripts/course.py test-java   # Gradle dans Docker
```

## Exécution avec Docker Compose

```bash
python scripts/course.py compose-up      # docker compose up --build --detach --wait
python scripts/course.py integration     # contrat HTTP + chemin événementiel de bout en bout
python scripts/course.py resilience      # RabbitMQ arrêté : réservation acceptée, fait livré au retour
python scripts/course.py compose-test    # tout, y compris l'arrêt volontaire de pricing (503)
python scripts/course.py compose-down
```

Variantes :

```bash
EVENTS_TRANSPORT=redis-lists docker compose up -d car-rental-service insurance-service   # référence Redis Lists
EVENTS_RENTAL_CONFIRMED_VERSIONS=2 docker compose up -d car-rental-service              # retrait de V1
docker compose --profile observability up -d prometheus                                  # http://localhost:9090
```

Endpoints utiles :

```text
POST http://localhost:8080/rentals                       {"customerId","plateNumber","days","options"}
GET  http://localhost:8080/rentals/{rentalId}
GET  http://localhost:8080/rentals?customerId=…&status=ACTIVE
POST http://localhost:8080/rentals/{rentalId}/return
GET  http://localhost:8080/rentals/stats/by-category
GET  http://localhost:8080/cars | /cars/ABC123/quote?days=3
GET  http://localhost:8081/insurance/offers/{rentalId}
POST http://localhost:8081/insurance/offers/{rentalId}/accept
GET  http://localhost:8081/rental-views/{rentalId}
GET  http://localhost:8000/stats/quotes | /stats/demand
GET  http://localhost:{8080,8081}/actuator/prometheus
GET  http://localhost:8080/admin/outbox                  (en-tête X-Admin-Token)
GET  http://localhost:8081/admin/dead-letters/{insurance|rental-query}
POST http://localhost:8081/admin/dead-letters/{consumer}/replay?limit=1
POST http://localhost:8081/admin/rental-views/rebuild
http://localhost:15672                                   (RabbitMQ, ops-admin / ops-admin-dev)
```

Les identifiants par défaut (`local-dev-only`, `*-dev`) sont **réservés au
développement**. Ils se remplacent par variables d'environnement (voir
`docker-compose.yml`). Les rentals `RENT-FLAKY-*` et `RENT-POISON-*`
déclenchent une injection de panne pédagogique dans insurance-service :
mettre `FAILURE_INJECTION_TRANSIENT_PREFIX=` et
`FAILURE_INJECTION_PERSISTENT_PREFIX=` pour la désactiver.

## Intégration continue

- `ci-car-rental.yml`, `ci-insurance.yml`, `ci-pricing.yml` : tests, qualité,
  image ; sur `main`, publication GHCR par digest, signature Cosign, SBOM,
  attestations et Trivy. Ils se déclenchent aussi sur `contracts/**` (tests de
  contrat).
- `ci-integration.yml` : la plateforme complète dans Compose, `integration`,
  `resilience`, puis le mode dégradé (pricing arrêté).
- `ci-security.yml` et `ci-dependencies.yml` : Gitleaks et revue des
  dépendances.

## Organisation

```text
apps/                 Les trois microservices
contracts/events/     Contrats d'événements versionnés (JSON Schema + exemples)
infra/rabbitmq/       Topologie (definitions.json), configuration, identités par service
infra/observability/  Prometheus et règles d'alerte
rendus/               Rendus Quarto des labs EDA (01 à 08) et des fonctionnalités NoSQL
course/               Supports Quarto du cours DevOps d'origine
docs/                 État de référence et checkpoints du cours d'origine
scripts/course.py     Commandes portables (tests, Compose, intégration, résilience)
tests/integration/    Tests boîte noire du graphe de services
```

Rendre les rapports : `cd rendus && quarto render` (ou `quarto preview`).

## Limites connues

- Un seul nœud RabbitMQ et MongoDB (pas de files quorum, pas de réplication réelle).
- Pas de TLS entre services ni vers le courtier ; API métier non authentifiée.
- Catalogue de voitures en mémoire (la disponibilité est reconstruite depuis MongoDB au démarrage).
- Kafka (lab 08) est seulement conçu, conformément à l'énoncé.
- Aucun manifeste Kubernetes (hors périmètre de ce checkpoint).
