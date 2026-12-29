# 04 - PostgreSQL Database Design (baseline v1.1; design only, no migration created or applied)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

Central database `audit_service` (D-A02). Migrations: Flyway, forward-only; **numbers are derived from the accepted repository checkpoint at BATCH-12 (D-A17)**; no applied migration is ever modified; V19 is untracked B07 work, so no number is assumed. Flyway's history table is not a business table.

## Table classification (REQUIRED_MVP = exactly the TL baseline)
| Table | Database | Class | Responsibility | Rationale |
|---|---|---|---|---|
| audit_events | audit_service | REQUIRED_MVP | Append-only central store of AuditEvent envelopes (relational columns + JSONB); also holds audit-service self-events (export/replay/sensitive reads) | Core responsibility; APP-07 audit trail |
| audit_ingestion_failures | audit_service | REQUIRED_MVP | Poison/invalid/conflicting messages with sanitized evidence; never silently dropped | INTEGRITY_CONFLICT and SOURCE_MISMATCH must be recorded without overwrite |
| audit_source_checkpoints | audit_service | REQUIRED_MVP | Per source: last COMPLETE full-scope reconciliation (start time, counts, open discrepancies). NOT a skip-watermark and NOT a deletion permit | Round-2: redefined (doc 28) |
| audit_reconciliation_runs | audit_service | REQUIRED_MVP | One row per reconciliation execution | Evidence that a full-scope run completed |
| audit_reconciliation_items | audit_service | REQUIRED_MVP | Open/closed discrepancies per event id (8 kinds incl. ORPHAN_IN_CENTRAL) | Distinguishes the required gap kinds |
| audit_access_logs | audit_service | DEFERRED | (not created) sensitive access/export is audited as AuditEvents in audit_events | D-A12 APPROVED: a separate table is not mandatory |
| audit_export_jobs | audit_service | DEFERRED | (not created) bounded synchronous export | D-A13 APPROVED_WITH_CONDITIONS |
| audit_integrity_checkpoints | audit_service | DEFERRED | (not created) cryptographic tamper-evidence | D-A11 DEFERRED |
| audit_retention_runs | audit_service | REJECTED | No retention execution exists in the MVP (D-A08: no automatic deletion) | Rejected |
| audit_source_event | identity_service + ticketing_platform | REQUIRED_MVP | IMMUTABLE audit event content (envelope + fingerprint); written in the business transaction | D-A03 APPROVED: content separated from delivery state |
| audit_delivery_state | identity_service + ticketing_platform | REQUIRED_MVP | MUTABLE relay state: status, lease owner/token/expiry, attempts, published_at; created atomically with the event | D-A03 APPROVED |

## ERD (logical references by value; no cross-database FK)
```
SOURCE DBs (identity_service, ticketing_platform)             CENTRAL DB (audit_service)
 audit_source_event (immutable) 1---1 audit_delivery_state       audit_events (PK event_id) <-- logical ref -- audit_ingestion_failures
        |  published via Kafka (source-specific topics)           audit_reconciliation_runs 1---* audit_reconciliation_items
        +-- read via /internal manifest + point lookup ---------> audit_source_checkpoints (per source)
```

## audit_events
PK `event_id UUID`. Columns in doc 05. Constraints: outcome/actor_type/origin CHECK lists; `fingerprint ~ '^[0-9a-f]{64}$'`; `chk_live_has_seq CHECK ((origin='LIVE') = (source_seq IS NOT NULL))` (imports never carry a fabricated sequence); `uq_source_seq UNIQUE (source_service, source_seq)`; `chk_observed_not_authoritative` (LOCAL_PROVISIONAL_ADMISSION_OBSERVED only with outcome OBSERVED); trigger `audit_events_append_only` rejects UPDATE/DELETE/TRUNCATE.
Self-events of the audit service (`source_service='audit-service'`, actions AUDIT_*): `source_seq` comes from a dedicated sequence object `audit_self_seq` (a sequence is not a table); they are central-origin and are not reconciled against a ledger. They exist only centrally, so central backups are mandatory (doc 30).
Indexes (btree; each tied to a query in doc 17): `(occurred_at DESC, event_id DESC)`; `(resource_type, resource_id, occurred_at DESC, event_id DESC)`; `(actor_id, occurred_at DESC, event_id DESC) WHERE actor_id IS NOT NULL`; `(correlation_id) WHERE correlation_id IS NOT NULL`; `(scope_event_id, occurred_at DESC) WHERE scope_event_id IS NOT NULL`; `(domain, action, occurred_at DESC)`. **No GIN, no partitioning** (no workload model).

## Other central tables (columns in doc 05)
- `audit_ingestion_failures`: kinds `INVALID_SCHEMA, FORBIDDEN_FIELD, INTEGRITY_CONFLICT, SEQ_COLLISION, SOURCE_MISMATCH, UNEXPECTED_ERROR, DESERIALIZATION`; sanitized evidence only (ids, reason codes, no parser text).
- `audit_reconciliation_runs/items`: full-scope runs; item kinds NOT_YET_PUBLISHED, PUBLISHED_NOT_INGESTED, IN_DLT, MISSING_IN_CENTRAL, CONFLICT, SOURCE_UNAVAILABLE (run-level), ORPHAN_IN_CENTRAL (doc 28).
- `audit_source_checkpoints`: informational record of the last COMPLETE run; **not** a skip watermark, **not** a deletion permit.

## Source tables (identity_service, ticketing_platform)
`audit_source_event` (immutable) and `audit_delivery_state` (mutable) - DDL, triggers and relay in doc 27.

## Timestamp semantics
`occurredAt` = source server decision time (UTC, ms); `client_observed_at` = device clock, informational; `ingested_at` = central `now()`. All TIMESTAMPTZ. Existing identity tables and `outbox_events.created_at` use zone-less `TIMESTAMP` (VERIFIED) - the ledger sets `occurred_at` explicitly in UTC.

## Roles, transactions, retention, backup
Roles (OPEN D-A10): `audit_migrator`, `audit_app`, `audit_maint` (no function in MVP: nothing to run), `audit_readonly`. Ingest: one DB transaction per record, then offset commit. Reconciliation: one short transaction per page. Retention: none automatic (D-A08, doc 30). Backup/restore: doc 30. No cross-database FK; no direct source-DB access.
