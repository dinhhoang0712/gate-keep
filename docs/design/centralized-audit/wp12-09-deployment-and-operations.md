# WP12-09 - Deployment, security and operations of the Centralized Audit Service

Status: implemented and verified in an ISOLATED deployment (project `qa-b12-wp1209`). **Nothing in this document has been applied to the shared
Development environment.** Section 8 is the reviewed-preflight package that must be approved before that happens.

## 1. Topology and trust boundaries

| Component | Reachable from | Notes |
|---|---|---|
| frontend NGINX (`:5173`) | browsers | the only public entry; proxies `/api/user/**` -> identity, `/api/admin/audit/**` -> audit-service, `/api/**` -> ticketing; `/internal/**` -> 404 |
| identity-service (`:8087` API, `:9087` management) | LAN (API, pre-existing), compose network (management) | `/internal/audit-source/**` and `/internal/v1/authority/check` need dedicated credentials |
| ticketing-platform (`:8091`->8080 API, `:9091` management) | LAN (API, pre-existing), compose network (management) | `/internal/audit-source/**` needs its dedicated credential |
| audit-service (`:8092` API, `:8093` management) | compose network only; **no host port** | API reached only through NGINX; management (health/metrics) never published or proxied |
| PostgreSQL `postgres:5432` | compose network, `127.0.0.1:5436` | three databases, six application roles, see section 3 |
| Kafka `broker` | compose network (`:29092`), `127.0.0.1:9092` | SASL/SCRAM-SHA-512 on **both** listeners, ACL authorizer, no anonymous listener |
| ZooKeeper | compose network only (host port removed) | stores ACLs and SCRAM credentials |
| kafka-ui | `127.0.0.1:8086` | metadata-only principal: it cannot read any topic |

SASL_PLAINTEXT does not encrypt. It authenticates and authorizes every client and is acceptable inside the compose network; any other network needs
SASL_SSL (open item, section 9).

## 2. Credentials (all from `.env`, placeholders in `.env.example`, never committed)

| Credential | Held by | Grants | Rotate by |
|---|---|---|---|
| `KAFKA_ADMIN_PASSWORD` (`broker-admin`) | broker (inter-broker), `kafka-provision` job | Kafka super user. **No application holds it.** | change `.env`, `docker compose up -d` (re-runs the init job, then restart broker) |
| `KAFKA_IDENTITY_PASSWORD` (`identity-service`) | identity-service | WRITE own audit topic + its business topics | change `.env`, re-run `kafka-security-init`, restart the service |
| `KAFKA_TICKETING_PASSWORD` (`ticketing-platform`) | ticketing-platform | WRITE own audit topic, READ/WRITE its business topics, group `ticketing-platform-*` | same |
| `KAFKA_AUDIT_PASSWORD` (`audit-service`) | audit-service | READ both audit topics, group `audit-service-ingest`, WRITE only `audit.events.dlt.v1` | same |
| `KAFKA_UI_PASSWORD` (`kafka-ui`) | kafka-ui | DESCRIBE only | same |
| `IDENTITY_DB_PASSWORD` / `TICKETING_DB_PASSWORD` | Flyway only (owner roles `identity_app` / `ticketing_app`) | DDL | `ALTER ROLE` via `postgres-provision` does NOT touch these (pre-existing roles); use `ALTER ROLE` |
| `IDENTITY_RUNTIME_DB_PASSWORD` / `TICKETING_RUNTIME_DB_PASSWORD` | identity / ticketing at runtime | DML; ledger INSERT/SELECT only | change `.env`, `docker compose up -d` (provision job re-applies it) |
| `AUDIT_MIGRATOR_DB_PASSWORD` | audit-service Flyway only | DDL on `audit_service` | same |
| `AUDIT_APP_DB_PASSWORD` | audit-service at runtime | SELECT/INSERT on events; no UPDATE/DELETE | same |
| `AUDIT_READONLY_DB_PASSWORD` | reporting (none today) | SELECT | same |
| `AUDIT_AUTHORITY_SECRET` | audit-service -> identity `authority/check` | the Audit Service's OWN credential for that one endpoint (>= 32 chars); separate from `INTERNAL_AUTHORITY_SHARED_SECRET` used by ticketing | change `.env`, restart identity then audit |
| `AUDIT_RECONCILIATION_CREDENTIAL_IDENTITY` / `_TICKETING` | audit-service -> ONE source each | read-only manifest/point lookup of that source only; opens nothing else | change `.env`, restart that source then audit |

Scopes are enforced in code, not by convention: a credential is compared in constant time against exactly one purpose; a reconciliation credential does
not open the other source or the authority endpoint, and the authority secret does not open the reconciliation endpoints (verified in D5).

## 3. PostgreSQL privilege matrix

| Database | Owner / migration role (Flyway only) | Runtime role (the application) | Read-only |
|---|---|---|---|
| `identity_service` | `identity_app` (existing owner; legacy name kept so existing volumes need no ownership transfer) | `identity_runtime`: SELECT/INSERT/UPDATE/DELETE on business tables; **`audit_source_event`: SELECT, INSERT only**; `audit_delivery_state`: no DELETE/TRUNCATE; no DDL, owns nothing | - |
| `ticketing_platform` | `ticketing_app` | `ticketing_runtime`: same shape | - |
| `audit_service` | `audit_migrator` | `audit_app`: SELECT/INSERT on `audit_events`; no UPDATE/DELETE/TRUNCATE; limited UPDATE on bookkeeping columns; `audit_leases` SELECT/INSERT/UPDATE; reviews SELECT/INSERT | `audit_readonly` |

The append-only ledger is protected three ways: **privilege** (the runtime role has no UPDATE/DELETE/TRUNCATE and does not own the table), **trigger**
(BEFORE UPDATE/DELETE/TRUNCATE, second layer), and **provisioning** (`docker/postgres/provision-service-roles.sh` and Flyway V8 / V23 re-assert it).

Provisioning (`postgres-provision`, idempotent, safe to run on every `up`):

- NEW volume: `docker/postgres/init.sql` creates the two owner roles/databases (unchanged); the job then creates the runtime roles and `audit_service`.
- EXISTING volume: `init.sql` does not re-run, the job alone creates what is missing and grants on the existing objects. Nothing is dropped or reassigned.
- Roles' passwords are (re)applied from the environment on every run (this is the rotation mechanism).

## 4. Kafka

Explicit topics (auto-create disabled; applications hold no CREATE ACL): `audit.events.identity.v1` (3 partitions, 30 d), `audit.events.ticketing.v1`
(3, 30 d), `audit.events.dlt.v1` (3, 90 d; DLT partitions >= source partitions), plus the ten existing business topics and their `.DLT` (1 partition, 7 d,
names unchanged). ACL matrix: `docker/kafka/provision.sh`; the live list is captured in `docs/qa/centralized-audit/phase10/`. ANONYMOUS and wildcard
principals have no ACL; the only super user is the broker's own principal.

## 5. Operations: health, metrics, alerts

Probes (management listener): `/actuator/health/liveness`, `/actuator/health/readiness` (audit-service readiness = state + database + ingestion loop).
Metrics: `/actuator/prometheus` on `:8093` (audit) / `:9087` (identity) / `:9091` (ticketing); never published, never proxied.

| Alert | Expression (suggested) | Meaning / action |
|---|---|---|
| Relay backlog | `audit_relay_backlog_events > 100 for 5m` | a source cannot publish (broker/ACL/credential); events are safe in the ledger |
| Relay stuck | `audit_relay_oldest_unpublished_age_seconds > 900` | same, by age |
| Consumer lag | `audit_ingest_consumer_lag_records > 1000 for 10m` or `== -1 for 5m` | ingestion behind or cannot read the broker |
| Consumer dead | `audit_ingest_consumer_seconds_since_poll > 90` | consumer thread wedged (readiness also goes DOWN) |
| DLT / quarantine | `audit_ingestion_unresolved_failures > 0` for 15m or `increase(audit_ingest_quarantined_total[10m]) > 0` | events quarantined; a person must resolve (never auto-deleted) |
| Reconciliation stale | `audit_reconciliation_last_complete_age_seconds > 3 * interval` or `== -1` | no COMPLETED run: the system cannot assert completeness |
| Reconciliation failing | `audit_reconciliation_last_run_failed == 1 for 15m` | the last finished run was SOURCE_UNAVAILABLE/FAILED |
| Discrepancy | `audit_reconciliation_open_items{kind=~"CONFLICT\|ORPHAN_IN_CENTRAL\|MISSING_IN_CENTRAL"} > 0` | investigate; these never auto-close (CONFLICT/ORPHAN) |
| Self-audit failing | `increase(audit_query_self_audit_failed_total[5m]) > 0` | sensitive reads are being refused (fail closed) |

No Prometheus/Alertmanager is part of the compose stack (new infrastructure needs approval); these are the contract for the one the operator runs.

## 6. Multi-instance coordination

PostgreSQL leases (`audit_leases`) coordinate reconciliation (`reconcile:<source>`), operator/automatic replay (`replay`) and per-administrator export
(`export:<adminId>`). Ownership is decided by the database clock; every takeover increments a fence; a holder renews per page and its final write is
guarded by the lease (stale-worker protection). No transaction spans a network call. No Redis or other infrastructure is added. A crashed owner blocks
others only until its lease expires (default 60 s); the new owner marks the orphaned RUNNING run FAILED.

## 7. Start-up, shutdown and failure behaviour

- Start order (compose): postgres -> `postgres-provision`; zookeeper -> `kafka-security-init` -> broker -> `kafka-provision`; identity -> ticketing -> audit-service -> frontend.
  A one-shot job that fails stops the dependent services from starting (fail closed rather than run unprovisioned).
- Audit-service shutdown is graceful (`server.shutdown=graceful`, 25 s phase timeout, 40 s container grace); the consumer commits only handled offsets, so a
  restart resumes without loss or duplicate central rows (event_id is unique).
- Broker outage: sources keep recording to the ledger and the relay backs off; backlog metric rises; on return the relay drains and the central store catches up.
- Database outage: ingestion pauses and retries (nothing acknowledged), readiness goes DOWN, the API answers 503, nothing is dropped.

## 8. Shared Development preflight package (REVIEW BEFORE ANY APPLY)

Sanitized inventory (read-only inspection on 2026-12-16; no secrets, no writes):

| Item | Observed |
|---|---|
| Compose-managed Development containers | `broker` (cp-kafka 7.5.0, PLAINTEXT), `zookeeper`, `kafka-ui`, `object-storage`; no application containers (applications run on the host) |
| PostgreSQL | two legacy containers `postgres-identity-service` (host 5436) and `postgres-ticketing-platform` (host 5437); the single shared `postgres` of `docker-compose.yml` is **not running** (topology migration of `docs/postgres-migration.md` not yet performed) |
| Leftover databases | `wp01_identity_20261210`, `wp01_ticketing_20261210`, `b06_restore_check` (not touched) |
| identity_service Flyway history | 1,2,3,4,5 -> pending V6, V7, V8 |
| ticketing_platform Flyway history | 1..19 -> pending V20, V21, V22, V23 |
| audit tables / `audit_service` database | absent |
| Kafka topics | the ten business topics (1 partition, RF 1) and `__consumer_offsets`; no audit topics, no `.DLT`; consumer groups `ticketing-platform-{catalog,checkin,notification}` (match the prefix ACL) |
| Kafka security | none (PLAINTEXT, no ACL) |

Deployment sequence (each step has an owner approval and a stop condition):

1. Back up: `pg_dump -Fc` of `identity_service` and `ticketing_platform` from the legacy containers (procedure in `docs/postgres-migration.md`); record the
   Flyway histories above; export the Kafka topic list and consumer-group offsets; copy `.env` aside (never into the repository).
2. Complete the topology migration of `docs/postgres-migration.md` (legacy containers -> single `postgres`) if the target is the compose Postgres. Stop.
   Verify row counts equal the backups.
3. Add the new variables of `.env.example` to `.env` with fresh high-entropy values (Kafka x5, DB x5, three audit credentials).
4. Stop the application writers (frontend, ticketing, identity). Kafka consumers stop with them.
5. `docker compose up -d zookeeper kafka-security-init broker kafka-provision` - replaces the PLAINTEXT broker with the SASL/ACL broker. Topics/offsets live in the
   broker volume (none declared today: the existing broker is ephemeral, so re-provisioning recreates the business topics; in-flight outbox messages are
   re-published from the `outbox_events` tables by the existing relays). Stop condition: `kafka-provision` exit code != 0.
6. `docker compose up -d postgres postgres-provision` - creates roles/database; verify the privilege checks of section 3.
7. `docker compose up -d --build identity-service` (Flyway V6-V8 as owner), then `ticketing-platform` (V20-V23), then `audit-service` (V1-V4), then `frontend`.
8. Verify: health, relays draining, central count, a COMPLETED reconciliation, ADMIN query through NGINX.

Rollback boundaries:

- Before step 5: nothing changed; abort freely.
- After step 5: revert the broker to the previous compose definition (`git checkout` of `docker-compose.yml`) and restart; applications revert to PLAINTEXT config.
  Business topics are recreated by auto-create; outbox rows not yet published are re-sent.
- After step 7 (migrations applied): **Flyway migrations are not reversed**; the rollback is restoring the step-1 `pg_dump` into the databases, then redeploying the
  previous images. V6-V8 / V20-V23 are additive (new tables, a no-op/privilege migration); the previous application version ignores them, so rolling the
  **application** back without restoring data is also possible for identity/ticketing. The `audit_service` database can simply be dropped (nothing else reads it).
- Never: `docker compose down -v`, volume deletion, or reuse of the isolated project's volumes.

## 9. Open items carried forward

SASL_SSL/TLS outside the compose network; Prometheus/Alertmanager deployment; benchmark of lease TTL and reconciliation cost (BATCH-14); runtime split of the
legacy two-container Postgres topology; production secret manager; consumer-group offset migration if the broker volume is introduced; full reactor
regression (WP12-10) and cutover (BATCH-12B).
