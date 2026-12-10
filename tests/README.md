# Tests système

Les tests présents dans `apps/` couvrent les composants isolés (unitaires,
MockMvc, tests de contrat JSON Schema). Ce répertoire contient les tests boîte
noire du système assemblé par Docker Compose :

| Fichier | Vérifie |
|---|---|
| `integration/test_inter_service.py` | Contrat HTTP `car-rental → pricing` (devis, 404, 400) |
| `integration/test_event_flow.py` | Chemin événementiel complet : réservation → offre d'assurance → acceptation idempotente → projection `rental_views` → classement de la demande ; `409` sur un identifiant dupliqué ; jeton d'exploitation ; message empoisonné envoyé en DLQ |
| `test_course.py` | Tests unitaires de `scripts/course.py` |

Le scénario `python scripts/course.py resilience` complète ces tests : il
arrête RabbitMQ, réserve une voiture, vérifie que le fait attend dans l'outbox
et qu'il est livré au redémarrage du courtier.
