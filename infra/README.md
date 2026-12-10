# Infrastructure

| Dossier | Contenu |
|---|---|
| `rabbitmq/definitions.json` | Topologie versionnée : exchanges `rental.events`, `insurance.events` (topic), `events.retry`, `events.dead-letter` (direct), une file par abonnement avec ses `.retry` (TTL 5 s) et `.dlq`. Importée au démarrage du courtier. |
| `rabbitmq/rabbitmq.conf` | Import des définitions, métriques Prometheus par objet. |
| `rabbitmq/init-users.sh` | Une identité RabbitMQ par microservice (moindre privilège), créée depuis des variables d'environnement : aucun secret versionné. |
| `observability/prometheus.yml` | Scrape des deux services Java et du courtier. |
| `observability/alerts.yml` | Âge de l'outbox, lignes en échec, arriéré des files, taux de retry, lettres mortes, SLO de latence. |

Le système complet est décrit dans `docker-compose.yml` à la racine. Les
images d'infrastructure y sont épinglées par digest.
