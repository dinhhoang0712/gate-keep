# 05 - Data Dictionary

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

## audit_events (REQUIRED_MVP)
| Column | Type | Null | Constraint | Meaning |
|---|---|---|---|---|
| event_id | UUID | N | PK | Stable id generated at source |
| schema_version | VARCHAR(8) | N |  | Envelope version e.g. 1.0 |
| source_service | VARCHAR(40) | N |  | identity-service \| ticketing-platform \| audit-service |
| source_seq | BIGINT | Y | UNIQUE with source_service | Ledger sequence; NULL only for IMPORTED |
| domain | VARCHAR(20) | N |  | IDENTITY\|CATALOG\|PAYMENT\|CHECKIN\|OFFLINE\|AUDIT |
| actor_type | VARCHAR(20) | N | CHECK |  |
| actor_id | VARCHAR(128) | Y |  | User id / device id; NULL for UNAUTHENTICATED/SYSTEM |
| actor_roles | TEXT[] | Y |  | Server-resolved roles at decision time |
| role_source | VARCHAR(20) | N |  | SERVER_RESOLVED \| NONE |
| action | VARCHAR(64) | N |  | See catalog |
| resource_type | VARCHAR(40) | N |  |  |
| resource_id | VARCHAR(128) | Y |  | NULL when the resource is unknown (e.g. garbage QR) |
| scope_event_id | UUID | Y |  | Business event the fact relates to |
| outcome | VARCHAR(12) | N | CHECK |  |
| reason_code | VARCHAR(64) | Y |  |  |
| occurred_at | TIMESTAMPTZ | N |  | Source server time |
| client_observed_at | TIMESTAMPTZ | Y |  | Device/client time, informational |
| correlation_id | VARCHAR(64) | Y |  | Request chain |
| causation_id | UUID | Y |  | event_id of the causing audit event |
| request_id | VARCHAR(64) | Y |  | Single HTTP request; differs from event_id |
| before_state | JSONB | Y |  | Allowlisted |
| after_state | JSONB | Y |  | Allowlisted |
| metadata | JSONB | Y |  | Allowlisted |
| fingerprint | CHAR(64) | N | CHECK | SHA-256 canonical |
| origin | VARCHAR(10) | N | CHECK | LIVE \| IMPORTED, default LIVE |
| ingested_at | TIMESTAMPTZ | N |  | default now() |
| kafka_topic/partition/offset | TEXT/INT/BIGINT | Y |  | Diagnostics only; not identity |

## audit_ingestion_failures (REQUIRED_MVP)
`failure_id BIGSERIAL PK`, `kind VARCHAR(24) NOT NULL CHECK`, `event_id UUID NULL`, `source_service`, `reason_code VARCHAR(64)`, `sanitized_evidence JSONB NULL` (ids/codes only), `kafka_topic`, `kafka_partition`, `kafka_offset`, `received_at TIMESTAMPTZ DEFAULT now()`, `resolved_at`, `resolved_by`, `resolution_note VARCHAR(500)`. Index `(kind, received_at DESC) WHERE resolved_at IS NULL`. Only the three resolution columns are updatable (trigger).

## audit_source_checkpoints (REQUIRED_MVP)
`source_service VARCHAR(40) PK`, `last_complete_run_id UUID`, `last_complete_started_at TIMESTAMPTZ`, `source_event_count BIGINT`, `central_event_count BIGINT`, `open_discrepancies INT`, `updated_at`. Informational (doc 28 section 7).

## audit_reconciliation_runs / items (REQUIRED_MVP)
Runs: `run_id UUID PK`, `source_service`, `status {RUNNING, COMPLETED, SOURCE_UNAVAILABLE, FAILED}`, `started_at`, `finished_at`, `source_count`, `matched_count`, `discrepancy_count`. Items: `item_id BIGSERIAL PK`, `run_id`, `event_id UUID`, `kind` (8 kinds, doc 28), `detail VARCHAR(200)`, `opened_at`, `closed_at`. UNIQUE `(source_service, event_id, kind) WHERE closed_at IS NULL` - one open item per id and kind. Matched events are not stored.

## DEFERRED / REJECTED (not created)
`audit_access_logs`, `audit_export_jobs`, `audit_integrity_checkpoints` DEFERRED; `audit_retention_runs` REJECTED (doc 04).

## Source ledger (identity_service, ticketing_platform)
`audit_source_event(source_seq BIGSERIAL PK, event_id UUID UNIQUE, schema_version, fingerprint CHAR(64), envelope JSONB, occurred_at, created_at)` - IMMUTABLE.
`audit_delivery_state(event_id UUID PK FK, status, claim_owner, claim_token, lease_expires_at, attempts, next_attempt_at, last_error, published_at, updated_at)` - MUTABLE. Full DDL and invariants: doc 27.
