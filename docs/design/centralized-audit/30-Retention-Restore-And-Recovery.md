# 30 - Retention, Restore and Recovery (supersedes doc 18 retention rules and doc 08 section 7)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

## 1. Retention (D-A08 APPROVED)
| Data | MVP rule |
|---|---|
| `audit_source_event` (identity, ticketing) | kept; immutable; **no deletion path** (no cleanup job, no maintenance function, DELETE/TRUNCATE blocked) |
| `audit_delivery_state` | kept (PUBLISHED rows remain); only status columns change |
| `audit_events` (central) | kept; append-only; no automatic deletion |
| `audit_ingestion_failures`, reconciliation tables | kept; small |
| Kafka topics | finite retention (provisioned, e.g. 30 d); never a recovery dependency |
| Existing `outbox_events` | unchanged; ticketing 7-day cleanup untouched (it is not an audit source) |
The v1.0 'guarded cleanup after verified_through_seq' is **removed**. **A successful reconciliation is never a permission to delete** the only durable recovery source. A future retention feature (post-MVP, new decision) would first require two independently verified copies (e.g. verified backup + central store) and a self-audited, TL-approved procedure.

## 2. Recovery matrix
| Situation | What is intact | Recovery | Evidence of success |
|---|---|---|---|
| Kafka retention expired / topic lost / broker disk lost | ledgers, central DB | full-scope run finds MISSING_IN_CENTRAL; pull envelopes from the source point endpoint through the validated ingest path | zero open items |
| Audit Service down for days | ledgers, Kafka (within retention) | consume backlog; if beyond retention, pull recovery as above | zero open items |
| Audit DB restored from an OLDER backup | ledgers; Kafka offsets are AHEAD of the restored DB (irrelevant) | restore into a NEW database; run reconciliation; every post-backup event is MISSING_IN_CENTRAL and is pulled; checkpoint rows restored from the backup are informational only | zero open items (TC-AUD-015, E-10) |
| Audit DB lost, no backup | ledgers | rebuild entirely by pull recovery from both ledgers; self-events of audit-service (export/replay/sensitive reads) are NOT recoverable: they exist only centrally, so central backups remain mandatory | all source events restored; self-events lost |
| Source DB restored OLDER than central | central DB | ORPHAN_IN_CENTRAL (detail SOURCE_LEDGER_REGRESSION) for ids newer than the source backup; business data regressed too; nothing deleted, nothing re-created in the ledger (not fabricated); TL decision | documented incident |
| Source ledger row corrupted/missing | central copy | CONFLICT or ORPHAN; central copy is evidence; restoring the ledger row from the central copy is a TL-approved exception procedure, not automatic | manual |
| Both source and central restored older | backups only | run reconciliation after both; facts newer than the oldest backup are lost with the business data | accepted risk |

## 3. Backup rules (design)
- Central: logical dump of `audit_service` (+ Flyway history) per `docs/postgres-migration.md`; record sha256, row count, `count(*)` per source, newest `occurred_at` per source. Restore only into a NEW database/volume. No volume is deleted and no database reset without an explicit request and identified data (AGENTS.md).
- Source ledgers are part of the identity/ticketing database backups; the source backup cadence must not be lower than the central cadence for MVP sign-off (proposal; ledgers are the recovery source).
- After any restore: run a full-scope reconciliation and keep the report with the incident record.

## 4. Why no `verified_through_seq` dependency
Recovery never depends on an offset or checkpoint: it is a pure set difference of event ids (doc 28), so a stale or restored checkpoint cannot cause a miss.

## 5. Tests / experiments
TC-AUD-014, 015, 016 (no deletion path), E-10. AC-13, AC-43, AC-44.
