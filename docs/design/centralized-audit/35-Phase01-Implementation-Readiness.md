# 35 - BATCH-12 Phase 01: Implementation Readiness

Status: **PROPOSED for the Technical Lead implementation-readiness gate. Nothing here is approved or implemented.** Planning artifact only: no production code, migration, topic, dependency or service was touched. Reuses docs 00-34 and `docs/qa/centralized-audit/*`; no new architecture research.
Labels: VERIFIED (read in this phase), DOCUMENTED (existing design/QA text), PROPOSED, UNVERIFIED.

Execution order per Owner: close B07 -> accelerated B12 -> essential Admin Audit Center (B13) -> resume B08 -> rest. B08 production work is frozen; catalog entries AE-OFF-001..011 stay PROPOSED and receive no source integration.

## 1. Verified repository facts

| # | Fact | Label |
|---|---|---|
| 1 | Working tree is clean; B07 sources and migration `V19__checkin_idempotency_scoping.sql` are committed in `e686de8` ("update doc and audit service"). This supersedes the earlier "V19 untracked" statement (docs 26, 31, 34). Committed is not accepted: B07 still needs TL acceptance | VERIFIED |
| 2 | Ticketing migrations V1..V19 contiguous; next free number is **V20** | VERIFIED |
| 3 | Identity migrations: `V1__init.sql`, `V4_identity_integrity.sql`, `V5_security_events.sql`. The last two use a **single underscore**; Flyway 10 matches `V<ver>__<desc>` so they are likely ignored (default `validateMigrationNaming=false`), meaning `admin_user_audit` and `security_event` may never be created. Round-1 inventory SRC-01/02 marked these "VERIFIED" from code only | **UNVERIFIED - new finding F-ID-01** |
| 4 | Revoke already uses `UPDATE ... WHERE status='ACTIVE'` and returns `transitioned`; original `revoked_at` is therefore not overwritten. The actor is only logged (`log.info "AUDIT device.revoke"`); no durable actor column | VERIFIED |
| 5 | Implemented endpoints per module are listed in `system-audit-coverage-matrix.csv` (38 rows, from controller scan) | VERIFIED |
| 6 | The 46-event catalog does not cover implemented ticket types, coupons, guests, event images, ticket resend, waitlist, financial-case acknowledge and report CSV exports | VERIFIED gap |
| 7 | Compose, nginx, Kafka versions (kafka-clients 3.7.2, spring-kafka 3.2.8, cp-kafka 7.5.0 PLAINTEXT), relay holding locks across `send().get(5s)`: as in docs 01, 27, 29, 32 | DOCUMENTED (verified in earlier phase) |
| 8 | ORGANIZER can register/revoke devices (`CheckinDeviceController`), so write-side actors are ADMIN or ORGANIZER while audit reads stay ADMIN-only | VERIFIED |

## 2. Coverage matrix summary (deliverable 1)

Full file: `docs/qa/centralized-audit/system-audit-coverage-matrix.csv` (C-01..C-38). Totals: 21 rows covered by the existing catalog, 10 rows need **proposed delta events**, 5 rows not audited by design (reads/telemetry), 1 out of scope (VNPay), 1 frozen (B08).

Proposed catalog delta (does not renumber existing IDs; needs TL approval before the catalog changes): AE-IDN-009 EMAIL_VERIFIED, AE-IDN-010 PASSWORD_RESET_REQUESTED, AE-CAT-001 TICKET_TYPE_CREATED, AE-CAT-002/003 COUPON_CREATED/UPDATED, AE-CAT-004 GUESTS_INVITED, AE-CAT-005 EVENT_IMAGE_UPLOADED, AE-CAT-006 TICKET_RESENT, AE-CAT-007 WAITLIST_JOINED/LEFT/PROMOTED, AE-PAY-005 FINANCIAL_CASE_ACKNOWLEDGED, AE-RPT-001 REPORT_EXPORTED. Mandatory (authority over money, price, bulk PII): AE-CAT-001..003, AE-PAY-005, AE-RPT-001. Others supplementary.
Open points: confirm which `PATCH /api/event/{id}` transitions are publish/cancel (UNVERIFIED, WP12-05 task 1). Reading PII lists (`/api/user/admin/users`, admin payments) is not audited in MVP; TL may extend AE-AUD-001.

## 3. Decision register (deliverable 2)

Existing IDs and wording unchanged (doc 23, doc 34 section 2). Approved earlier by TL: A01-04, 06, 08, 09, 12, 17; A13 with conditions; A11 deferred.

| ID | Exact existing wording | Disposition now | Evidence / basis | Blocks |
|---|---|---|---|---|
| D-A05 | "Organizer-scoped audit reads" | **Resolved by Owner directive** (section 3: "ADMIN-only centralized audit query APIs"); Organizer scope deferred. Record for TL ratification | directive text | none |
| D-A07 | "Audit read-lag objective" | OPEN; recommend design target p95 < 30 s, no SLA until measured | relay poll 2 s (doc 27) | WP12-09 SLO publication only |
| D-A10 | "Database roles: one runtime role vs split reader/writer pools" | OPEN; recommend one runtime role `audit_app` (INSERT, SELECT) + `audit_migrator` + `audit_readonly` | doc 16 | WP12-02 role script |
| D-A14 | "DLT alert thresholds and max consumer pause" | OPEN; recommend decide from E-07 result | doc 29 s2 | WP12-09 alert rules, E-07 sign-off |
| D-A15 | "Kafka transport encryption/authentication (currently PLAINTEXT)" | OPEN; recommend per-source topics + SASL/SCRAM+ACL if E-08 feasible, else accepted risk recorded. Directive requires ACL requirements to be defined: delivered in section 7 | cp-kafka 7.5.0 PLAINTEXT, doc 29 | WP12-02/04/05 broker/producer config |
| D-A16 | "Canonical JSON (RFC 8785) implementation: new library vs in-house deterministic serializer" | OPEN; recommend in-house serializer, no new dependency (consistent with "do not install dependencies") | 34 vectors Python==Node | WP12-03 |
| D-A18 | "Historical import scope" | OPEN; recommend no import; consistent with "do not fabricate history" | doc 18 | none |

R2-01..R2-15: dispositions in doc 34 section 1; unchanged here.

## 4. Database and contract readiness (deliverable 3)

| Item | Readiness | Gap |
|---|---|---|
| Source tables `audit_source_event`, `audit_delivery_state` | DESIGN_READY (doc 27 s2 illustrative DDL; doc 05) | final DDL, privilege matrix and trigger tests at WP12-04/05; migration numbers: ticketing V20+, identity see F-ID-01 |
| Central tables (5) | DESIGN_READY (docs 04/05, `database-table-inventory.csv`) | audit DB owns Flyway V1.. in its own database; roles per D-A10 |
| Privilege matrix | PROPOSED (doc 16): `audit_app` INSERT/SELECT on `audit_events`, INSERT/UPDATE on failures/checkpoints/reconciliation; UPDATE/DELETE/TRUNCATE revoked + trigger on `audit_events` | superuser not protected (stated limitation) |
| Provisioning on existing Docker volumes | PROPOSED: a new `postgres-audit-service` container/volume; existing volumes never reset (AGENTS.md) | Compose change = shared contract, WP12-09 |
| Envelope / canonicalization | Python and Node 34/34 vectors; **Java NOT_EXECUTED** | E-09 gate before WP12-04/05 |
| Event-specific allowlists | per-action allowlist columns in the coverage matrix | final schemas per event at WP12-03 |

## 5. Kafka and reconciliation verification checklist (deliverable 5)

Kafka: (1) producer `acks=all`, `enable.idempotence=true`, asserted by test (E-05); (2) partition key = `resource_id` (per-resource order best effort, no global order claimed); (3) topics `audit.events.identity.v1`, `audit.events.ticketing.v1` + `.DLT`, partitions DLT >= source (E-06); (4) consumer: persist event then commit offset, never the reverse; duplicate = no-op; same `event_id` + different fingerprint = CONFLICT failure row, original untouched; (5) TRANSIENT => pause + retry forever, never DLT, never drop (E-07); (6) permanent => sanitized failure row then DLT; DLT publish failure => keep consumer paused, offset not committed; (7) crash before DB commit => redelivery; after commit before offset => duplicate absorbed; (8) single broker: retention loss is covered by ledger pull replay (doc 30), not by Kafka.
ACL requirements (D-A15 option C): principal `audit-producer-identity` WRITE+DESCRIBE on `audit.events.identity.v1` only; `audit-producer-ticketing` likewise on its topic; `audit-consumer` READ on both topics, group `audit-service`, WRITE on `*.DLT`; no producer may read or write another source's topic. Not applied while PLAINTEXT stands.
Reconciliation: full-scope event_id set difference per run, never MAX(seq) or MAX(timestamp); compare `(event_id, fingerprint)`; source manifest endpoint with dedicated service credential; replay re-reads source ledger and feeds the normal ingestion path; checkpoints informational; reconciliation never mutates or deletes `audit_events`. Scenario list (Kafka outage, Audit Service outage, central DB outage, retention expiry, relay crash, consumer crash before/after commit, central restore, duplicate and conflicting replay) = `failure-scenario-matrix.csv` (33 rows) with tests TC-AUD-*.

## 6. B07 closure dependency plan (deliverable 4)

CLOSURE-05 / F7-12 remain B07 responsibilities; the Audit Service must not be required for revocation to succeed.
Smallest forward-compatible change (PROPOSED, not applied):
1. Migration `V20__checkin_device_revocation_actor.sql`: `ALTER TABLE checkin_devices ADD COLUMN revoked_by VARCHAR(255) NULL;` Existing revoked rows keep `revoked_by = NULL` meaning "unknown"; no backfill, no fabricated actor. Number V20 is the next free ticketing number as of `e686de8`; re-confirm at execution.
2. `CheckinDeviceRepositoryAdapter.revoke(deviceId, at, actor)`: `UPDATE checkin_devices SET status='REVOKED', revoked_at=?, revoked_by=? WHERE device_id=? AND status='ACTIVE'`. The existing conditional update already guarantees repeated revoke leaves original timestamp and (new) actor untouched.
3. `RevokeDeviceApplicationService` passes `command.actor()` (stable principal id preferred over email; confirm what `RevokeDeviceCommand.actor` carries at implementation) and keeps the log line only as diagnostics.
4. Audit integration (WP12-05): when `transitioned()` is true, write ledger event in the same transaction with deterministic id `JDK name-based UUID (`UUID.nameUUIDFromBytes`, v3) of deviceId + ":REVOKED"`; repeated revoke writes nothing; device row remains the authoritative evidence, the central event is a copy.
5. Tests: first revoke stores actor+time; second revoke by another actor keeps both; legacy NULL actor reported as unknown; revoke succeeds with Audit Service/Kafka down.
Remaining A7-0056 (TC-XB-CHK-RF-01, mandatory, PARTIAL): fixture tests for refund states `CLAIMED` and `UNCONFIRMED` at the D-15 financial guard (state-agnostic hold rule, `SUBMITTING/CONFIRMED/REJECTED->released` already executed). A7-0090 and A7-0094 stay deferred to hardware (explicit). B07 is not declared accepted; TL approval and evidence required. Any B07 source edit belongs to a B07 closure task, separate from B12 work packages.

## 7. Experiment execution plan (deliverable 6)

Definitions are the existing E-01..E-12 (doc 26 / doc 34 section 3); not changed. Coverage check against Owner-listed assumptions:

| Assumption | Covered by | Status |
|---|---|---|
| Java canonicalization | E-09 (+TC-AUD-043) | covered |
| Ledger overhead on check-in path | E-01 (needs committed B07 source: now available at `e686de8`, still waits for B07 acceptance per TL) | covered |
| Claim/ack, no lock during Kafka I/O | E-02 | covered |
| Kafka effective config / topics / pause | E-05, E-06, E-07 | covered |
| Late-commit reconciliation, cost | E-03, E-04 | covered |
| **PostgreSQL atomicity of business write + ledger insert and REQUIRES_NEW durability under crash/rollback** | not an experiment (only TC level) | **delta proposed: E-13** |
| **Idempotent persistence, duplicate and conflicting fingerprint under concurrent consumers** | not an experiment (only TC-AUD level) | **delta proposed: E-14** |

E-13/E-14 are new proposed IDs; existing IDs untouched; need TL approval before execution.
Isolation (all experiments): labelled scratch network and containers `qa-audit-*` (label `qa-audit-r2`), ports on 127.0.0.1 away from 5436/5437/9092/29092/2181, memory limits (zk 256m, broker 768m, pg 256m), images already local (postgres:16-alpine, cp-kafka 7.5.0, cp-zookeeper 7.5.0), synthetic data only, Maven offline (`-o`), harness under the session scratchpad. Cleanup: remove only labelled resources; verify none remain before and after; never touch the shared `broker`, `zookeeper`, `postgres-*`, `kafka-ui`, `object-storage`. Evidence per experiment: command log, effective config dump, `pg_locks`/`pg_stat_activity` snapshots, result table under `docs/qa/centralized-audit/experiments/` (NOT_EXECUTED until run). Stop conditions: a scratch resource collides with a shared port or name; a dependency would need download; any command would reach a shared container; resource limit exceeded; unexpected data in a scratch volume. Phase 01 authorizes preparation only; execution needs TL confirmation of this section.

## 8. Work packages (deliverable 7)

Detail with acceptance, tasks, files, tests, risks, rollback: `docs/qa/centralized-audit/work-package-register.csv` (WP12-01..10, WP13-01). Dependency chain: WP12-01 -> WP12-02, WP12-03 -> WP12-04/05 (parallel) -> WP12-06 -> WP12-07 -> WP12-08 -> WP12-09 -> WP12-10 -> WP13-01. B07 closure (section 6) precedes WP12-05 check-in integration.

## 9. Acceptance and regression traceability (deliverable 8)

Existing: 46 test cases (`audit-test-cases.json`), 50 acceptance criteria, `requirements-traceability.csv`, all NOT_EXECUTED. Delta needed (not yet written): tests for the 11 proposed delta events, E-13/E-14, CSV-injection export cases (doc 34 s1.1), and F-ID-01 Flyway naming check. Regression guards for BATCH-01..07 are focused suites only (no full regression unless requested): B07 V19 scoping tests, D-15 lock-order and financial-guard tests, MOCK checkout path test, VNPay-history-unchanged assertion (no VNPay initiation/recovery/refund enabled), identity auth tests.

## 10. Cross-batch roadmap (deliverable 9)

1. B07 closure (V20 revoked_by, A7-0056 fixtures, TL acceptance). 2. B12 per section 8 (accelerated). 3. B13 essential Admin Audit Center (WP13-01: list/filter/detail/export, freshness, ADMIN only, existing design system and routing). 4. Resume B08 (offline events AE-OFF-* onto the finished pipeline). 5. Remaining roadmap.

## 11. Blockers for implementation start

1. TL ratification of this readiness package and of E-13/E-14 and the catalog delta.
2. Decisions D-A07, 10, 14, 15, 16, 18 (D-A05 ratify) - none blocks WP12-01..03 except D-A16 (WP12-03) and D-A15 for broker config.
3. F-ID-01: confirm whether identity `V4_`/`V5_` migrations are applied (check with focused Flyway/Testcontainers run on scratch DB; do not read shared DB without approval).
4. Java canonicalization E-09 must pass before WP12-04/05.
5. Service credential mechanism (R2-07) and XA-22 traffic policy.
6. B07 acceptance + V20 closure before check-in ledger integration.
