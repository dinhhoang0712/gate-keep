# WP12-13 — Architecture consolidation and Development cutover readiness

Status: architecture verified by executable rules; cutover package prepared and **rehearsed on an isolated stack** (`docs/qa/centralized-audit/phase11/`). **No shared Development change has been made and none is authorised by this document.**

## 1. Final system boundaries (verified)

| Boundary | Rule | Verification |
|---|---|---|
| Identity owns identity business data | only identity-service reads/writes the identity DB; only its recorder writes its source ledger | `ArchitectureConformanceTest` (no cross-service imports), compose (each service has its own DB and runtime role) |
| Ticketing owns ticketing business data | same; business modules reach the ledger only through `AuditPort` / `AuditFact` / `AuditActor` / `AuditIds` / `AuditRefusals` | rule 3 of the test (no `shared.infrastructure.audit` import from catalog/payment/checkin/notification/reporting) |
| Audit Service owns the central store | `audit_events`, `audit_ingestion_failures`, `audit_reconciliation_*`, `audit_leases`, `audit_discrepancy_reviews` are referenced by audit-service only | rule 4 of the test; DB roles `audit_migrator`/`audit_app`/`audit_readonly` |
| Audit Contract is a library, not a service | no Spring/JDBC/Kafka; only Jackson | rule 1 of the test |
| Services share only `com.ticketing.audit.contract` | no service imports another's code | rule 2 of the test |
| Kafka is the asynchronous transport | SASL/SCRAM + ACL (WP12-09) | WP12-09 evidence |
| Source ledger = durable local capture | append-only; SUCCESS events in the business transaction | WP12-05/06 ITs, `Wp1205AuditIT` |
| Reconciliation + replay = recovery | eventId-ordered manifest, never time-windowed, so backdated imports are reconciled like any event | rehearsal C7 |

### Architectural defects found and corrected (not cosmetic)
1. **Package cycle `audit-service` query ↔ security.** The security filters imported `query.ApiExceptionHandler` and `query.SelfAuditRecorder` while the query controllers imported `security.*`. Fixed: `SelfAuditRecorder` moved to `security`; the shared problem+json body moved to `security.ProblemJson` (the query handler delegates). `query → security → persistence` is now acyclic; the test fails on any new cycle.
2. **Central `origin` was always `LIVE`.** The column existed (`LIVE|IMPORTED`) but nothing set it. Imported events (`metadata.historical_import`) are now stored as `IMPORTED` (test `IngestionProcessorIT`).
3. No other dependency-direction violation exists (checked by the five rules above, all green).

## 2. Legacy audit paths: decision

| Path | Decision | Why |
|---|---|---|
| `admin_user_audit` writer (identity) | **Keep, now switchable**: `audit.legacy.admin-user-audit.enabled` (env `AUDIT_LEGACY_ADMIN_USER_AUDIT_ENABLED`, default `true`). Turn off **after** cutover verification. | The replacement event carries actor id, roles, outcome, correlation and is delivered/reconciled; no code reads the table. Removal is deferred, not blind, because the live event links the legacy row (`legacy_id`) and the importer's duplicate prevention relies on that link until the import has run. |
| `security_event` writer (identity) | same switch `audit.legacy.security-event.enabled` | same |
| `checkin_records`, `payment_dispositions`, `payment_provider_events`, `payment_financial_cases`, `voided_tickets`, `checkin_devices`, outbox tables | **Retain** (authoritative or operational) | domain state is not replaced by audit events; operational logging untouched |
| Legacy tables themselves | **Retain**; drop only in a later, separately authorised cleanup after retention review | history for rows that cannot be imported (e-mail actors) lives only there |

Verified: with the legacy writer off the role change succeeds, no `admin_user_audit` row is written, the audit event is still recorded and reaches the central store (IT + rehearsal C9).

## 3. Known unaudited path (release gate, not implemented)
`OnlinePaymentApplicationService` (VNPay: IPN, sync, recovery, refund-required transitions) writes **no** audit event when it changes a payment's status. VNPay is disabled by the Owner decision (MOCK/FREE-only release) and the beans do not exist unless `ticketing.payment.vnpay.enabled=true`. Classification: DEFERRED_FEATURE. **Gate: VNPay must not be enabled in any shared environment until PAYMENT_CAPTURED_OR_CONFIRMED / FAILURE is recorded in the transition transaction and tested.**

## 4. Development cutover package (preflight → rollback)

Preconditions (all must be true; none is done by this work package): reviewed preflight sign-off; Project Owner authorization for shared Development changes; BATCH-07 / BATCH-08 baselines frozen (BATCH-08 offline events remain DEFERRED_FEATURE and are not part of this baseline).

### 4.1 Read-only schema preflight
1. Sanitized inventory of the two Dev databases (`\dt`, row counts of the legacy sources in §2 of `wp12-12-…`), Flyway history. Expected today: identity 1,4,5 (pending V6,V7,V8), ticketing 1–19 (pending V20–V23); **no** `audit_*` tables or `audit_service` DB (2026-12-16 inspection).
2. Confirm the **time zone** in which the identity JVM wrote `admin_user_audit`/`security_event` (`TIMESTAMP` without zone) → `AUDIT_BACKFILL_SOURCE_TIMEZONE`.
3. Confirm the legacy volume layout (two Postgres containers vs the single `postgres` in the repo compose) — `docs/postgres-migration.md` is a **separate** topology change; do not combine.
4. Confirm that V4/V5 "single underscore" files are ignored by Flyway (documented in V6) and no manual drift exists (V6 precondition fails loudly otherwise).
5. Migration numbering: ticketing ends V23 (V24–V26 reserved by BATCH-08), identity V8 (next V9), audit-service V4 (next V5).

### 4.2 Backups (required before any step that writes)
`pg_dump -Fc` of `identity_service` and `ticketing_platform` (and a test restore into a scratch database — rehearsed, rehearsal C2/C6). Kafka topics are empty of audit data before cutover; no Kafka backup needed. Record backup checksums in the cutover log.

### 4.3 Deployment order
1. Provision (idempotent, safe on existing volumes): `postgres-provision`, `kafka-security-init`, `kafka-provision` (WP12-09).
2. Start Kafka with SASL/ACL; audit-service with its own DB (migrations V1–V4 run as `audit_migrator`).
3. Deploy Identity and Ticketing **with `AUDIT_RELAY_ENABLED=false`**: Flyway applies V6–V8 / V20–V23 (ledger, privileges). Live recording starts; nothing is published yet.
4. `dry-run` both importers → review manifest (counts, exclusions, time zone) → sign-off.
5. `execute` (staged with `AUDIT_BACKFILL_LIMIT` if desired) → `verify` exits 0.
6. Enable the relays (`AUDIT_RELAY_ENABLED=true`, recreate).
7. Integration checks (§4.4). Legacy writers stay **on**.
8. After an agreed soak period and a clean reconciliation: switch the legacy writers off (§2). Later, separate decision: drop legacy tables.

### 4.4 Integration and reconciliation checks
Every ledger row `PUBLISHED`; central event ids + fingerprints equal the union of both ledgers; `origin=IMPORTED` count equals imported events; a completed reconciliation run with zero open MISSING/CONFLICT/ORPHAN; ADMIN query/export through NGINX returns historical events with their original timestamps; USER/ORGANIZER and stale roles refused; `/internal/*` 404 on the public proxy; no e-mail address in the central store.

### 4.5 Legacy compatibility plan
Old clients keep working: no API, DTO, route or event name changed. Legacy writers stay on through the soak; legacy tables stay. Host-run applications need SASL for Kafka at `localhost:9092` and the new management ports (WP12-09 report §3).

### 4.6 Rollback and recovery boundaries
| Stage | Rollback |
|---|---|
| before step 3 | nothing applied; stop |
| after 3 (migrations, relay off) | Flyway is forward-only; services keep working with the new schema (additive); rollback = redeploy previous images (additive tables are ignored) — no restore needed |
| after 5, relay still off | the import is append-only → restore the pre-import backup of the affected service DB (rehearsed) and repeat |
| after 6 | events are in Kafka/central; correcting needs the restore **and** a controlled central clean-up requiring explicit Project Owner authorization (never automated) |

### 4.7 Credential rotation prerequisites
All service credentials come from `.env` placeholders (`.env.example`): rotate before first shared use — Kafka SCRAM principals (`KAFKA_*_PASSWORD`; re-run `kafka-security-init`), runtime DB roles (`*_RUNTIME_DB_PASSWORD`, `AUDIT_*_DB_PASSWORD`; `postgres-provision` re-applies passwords), `AUDIT_AUTHORITY_SECRET`, `AUDIT_RECONCILIATION_CREDENTIAL_*`, `INTERNAL_AUTHORITY_SHARED_SECRET`. SASL_PLAINTEXT is accepted for isolated Development/demo only; TLS and the full alerting deployment are BATCH-14.

## 5. Residual risks (register)
* AE-ADM-001: a failed mandatory SUCCESS audit write rolls back an ACCEPTED admission (design decision recorded with BATCH-07).
* Time-zone assumption for the two `TIMESTAMP` legacy tables (parameterised; must be confirmed).
* Historical actors for identity/financial/device facts are unknown by design (e-mail only).
* VNPay unaudited path (§3).
