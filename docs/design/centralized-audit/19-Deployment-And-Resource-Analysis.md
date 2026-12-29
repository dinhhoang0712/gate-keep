# 19 - Deployment and Resource Analysis

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

## Shared instance vs independent instance
| Criterion | A: third DB in the shared `postgres` | B: separate PostgreSQL container |
|---|---|---|
| Containers added | 0 DB, +1 app | +1 DB, +1 app |
| Failure isolation | shared | independent |
| Credentials | separate role/DB (as `init.sql` does today) | fully separate |
| Backup scope | one instance backup covers all | per instance |
| Fit | development, CI | production-like, instructor demo of independence |
| Existing-volume impact | **manual provisioning needed** (init.sql runs only on empty volumes) | none on existing DB |
D-A02 APPROVED the dedicated logical database `audit_service`; the instance topology (A vs B) is not decided - recommendation unchanged: A for development, B via compose profile later.

## Required shared-contract changes (all DEFERRED to BATCH-12 after approval; none made)
1. `docker-compose.yml`: new `audit-service` service, env vars (documented in `.env.example`, secrets only in ignored `.env`), healthcheck count 2 -> 3 if A.
2. `docker/postgres/init.sql`: `audit_app` role + `audit_service` database; plus an **idempotent provisioning script** for existing volumes (never delete a volume).
3. `frontend/nginx.conf`: `location ^~ /api/admin/audit/` + `location ^~ /internal/ { return 404; }` (doc 32); `VITE_AUDIT_SERVICE_URL` for dev. No gateway, no Spring Cloud Gateway application (ADR-AUD-19).
4. Kafka: explicit provisioning of `audit.events.identity.v1`, `audit.events.ticketing.v1` and their `.DLT` (partitions, retention; DLT partitions >= source; method decided by E-06). No topic is created now.
5. Validation when implemented: `docker compose --env-file .env.example config --quiet`.

## Resource model (formula, assumptions marked UNMEASURED)
- Event size s ~ 1.2 KB envelope + indexes ~ 2x => **~3 KB/event** (UNMEASURED).
- Storage/day = events/day x 3 KB. Examples: 5,000/day -> ~15 MB/day (~5.5 GB/yr); 100,000/day -> ~300 MB/day (~110 GB/yr).
- Admission peak (course scale): a few gates scanning ~1-5/s; the 500 ev/s in TC-AUD-035 is a stress ceiling, not a forecast.
- Ledger cost per audited operation: one small INSERT in the business tx (UNMEASURED; must be measured in B14 on the check-in path).
- Relay throughput: 100 rows / 2 s default = 50 ev/s per instance; raise batch or loop while backlog exists.
- Audit app: one Spring Boot JVM; heap budget ~384-512 MB (assumption).
- Partitioning: **not justified**; revisit when `audit_events` approaches tens of millions of rows or a retention policy requires cheap drops.

## Operations
Health: Actuator liveness/readiness (as ticketing). Metrics (Prometheus registry present in ticketing; identity has actuator and a prometheus comment: verify): consumer lag, ingest rate, duplicates, conflicts, DLT depth, relay backlog (source), reconciliation discrepancies, `audit_source_write_failures_total`.
