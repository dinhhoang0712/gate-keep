# Docker cleanup evidence — BATCH-03 final closure (2026-12-11)

Written for: Technical Lead. Observed with `docker ps -a`, `docker volume ls`, `docker network ls`, `docker system df` after the last test run.

## 1. Preserved runtime (all healthy after the Docker Desktop restart)

| Container | Image | State |
|---|---|---|
| `postgres-identity-service` | postgres:16-alpine | Up, healthy |
| `postgres-ticketing-platform` | postgres:16-alpine | Up, healthy |
| `broker` (Kafka) | confluentinc/cp-kafka:7.5.0 | Up, healthy |
| `zookeeper` | confluentinc/cp-zookeeper:7.5.0 | Up, healthy |
| `kafka-ui` | provectuslabs/kafka-ui:v0.7.2 | Up, healthy |
| `object-storage` (RustFS) | rustfs/rustfs@sha256:69bd3c4d…cc68c | Up, healthy |

Volumes preserved: `reliable-event-ticketing_postgres-identity-data`, `_postgres-ticketing-platform-data`, `_postgres-data`, `_object-storage-data`, `_identity-service-keys`, `_ticketing-platform-keys`, and the earlier `b02-wp01-20261210_*` volumes. Network `reliable-event-ticketing_default` kept. Standard Dataset re-validated after all tests: **VALIDATION OK** (120 accounts, 60 banners/thumbnails READY, 0 ownership or image problems, baseline payments ≥ 10 and tickets ≥ 29 kept, 60 events, 0 `ZZ-E2E` remainders).

## 2. Temporary test containers

Maven integration tests start PostgreSQL 16, Kafka and RustFS through Testcontainers with **Ryuk enabled** (never disabled). After the last run: 0 containers labelled `org.testcontainers`, 0 Ryuk containers, no leftover temporary PostgreSQL/Kafka/RustFS containers. No persistent reusable Testcontainers were configured. Only one Maven build ran at a time.

## 3. Commands deliberately not used

No `docker system prune`, `docker volume prune`, `docker compose down -v`, no volume removal, no database reset or drop/truncate on the main databases, no restore of a backup over the main databases. The only deletions in the main database were the records created by the Playwright run itself (`ZZ-E2E*` events, their ticket types and tickets, image metadata and the three test image objects), removed by `cleanupTestData` (`web-test-cleanup.json`: 0 remaining, 60 events).

## 4. Processes started and stopped by this session

Started by the session (by PID, from `scripts/start-local.ps1`): mail-capture (2525), Identity (8087), Ticketing (8091), Vite (5173). Ticketing was restarted once more after the HTTP 201 change so the live suite exercised the new code; only the four PIDs of that chain (java app, two Maven java processes and their `cmd`) were stopped. No process belonging to another agent or to the Project Owner was stopped. The Docker engine itself was stopped and started again by the Project Owner during the session; all containers came back healthy and the dataset validated.

## 5. Pre-existing items not touched

`ticketing-platform`, `frontend` and `identity-service` containers (exited 12 days ago) and all `techradar-*` containers/volumes belong to earlier or unrelated work and were left as they were. Image cache and build cache were not cleaned (`docker system df`: images 48.7 GB, 39.3 GB reclaimable; build cache 28.3 GB) — cleanup of caches is left to the Project Owner.
