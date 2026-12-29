# 14 - Database Migration Proposal (PROPOSAL; **no migration file created or applied**)

Rules honoured: forward-only; no applied migration edited; next number **not assumed** (V19 is untracked WIP of BATCH-07; if accepted unchanged the next free version is V20, otherwise decided at implementation after the delta audit - IC-4). Names below use `M8-x` placeholders. Existing facts (SOURCE): `checkin_devices(device_id UNIQUE, event_id, status, api_key_hash UNIQUE, created_by, last_seen_at)` (V4, V7:11); `checkin_records` append-only audit with `(ticket_id, entry_no) WHERE outcome='ACCEPTED'` unique (V8:21) and WIP V19 partial unique on `idempotency_key` for authenticated outcomes + `request_fingerprint`; `events.event_id UNIQUE` (V1:6).

## M8-1 `checkin_offline_designations`
| Item | Proposal |
|---|---|
| Business justification | FR-CHK-06, AC-CHK-01-06/07, PD-04: persist the single offline authority, its lifecycle and closure |
| Columns | `designation_id UUID PK DEFAULT gen_random_uuid()`, `event_id UUID NOT NULL REFERENCES events(event_id)`, `device_id UUID NOT NULL`, `state VARCHAR(20) NOT NULL`, `designated_by VARCHAR(255) NOT NULL`, `designated_at TIMESTAMPTZ NOT NULL`, `terminated_at`, `terminated_by`, `terminated_reason VARCHAR(40)`, `closed_at`, `closure_kind VARCHAR(20)`, `version BIGINT NOT NULL DEFAULT 0` |
| Constraints | `CHECK state IN ('ACTIVE','TERMINATING','CLOSED_SYNCED','CLOSED_CESSATION')`; `CHECK ((state LIKE 'CLOSED%') = (closed_at IS NOT NULL))`; device must belong to the event: composite FK `(device_id, event_id) REFERENCES checkin_devices(device_id, event_id)` which needs a **new unique index on `checkin_devices(device_id, event_id)`** (trivially satisfied: `device_id` is already unique) |
| Indexes | **partial unique `(event_id) WHERE state IN ('ACTIVE','TERMINATING')`** (one open authority per event; DB backstop of AC-CHK-01-06 / 06-06); `(device_id, state)`; `(event_id, designated_at DESC)` |
| Existing data | table is new; no rows are created by the migration (no automatic designation of existing devices) |
| Historical records | designations are never deleted or reopened |

## M8-2 `checkin_offline_certificates`
`cert_id UUID PK`, `designation_id UUID NOT NULL REFERENCES ...`, `device_id`, `event_id`, `kid VARCHAR(64)`, `issued_at`, `not_before`, `not_after`, `snapshot_hash CHAR(64)`, `snapshot_count INT`, `snapshot_at`, `status VARCHAR(12) CHECK IN ('ISSUED','SUPERSEDED')`, `cnf_thumbprint CHAR(43) NULL`. Index `(designation_id, issued_at DESC)`, `(device_id, not_after)`. No private key, no JWS body stored (hash only: `jws_sha256 CHAR(64)`). Justification: audit of "who could admit offline until when" (doc 12). New table: no compatibility issue.

## M8-3 `checkin_offline_closures`
`closure_id UUID PK`, `designation_id UUID NULL UNIQUE`, `device_id UUID NULL` (for **legacy** devices), `kind VARCHAR(12) CHECK IN ('SYNC','CESSATION')`, `closed_at`, `closed_by`, `reference TEXT` (**NOT NULL** for CESSATION via CHECK), `residual_risk_acknowledged BOOLEAN NOT NULL`, `sync_batch_id UUID NULL`. `CHECK (designation_id IS NOT NULL OR device_id IS NOT NULL)`. Append-only.

## M8-4 `checkin_sync_batches`
`batch_id UUID PK`, `designation_id UUID NULL`, `device_id UUID NOT NULL`, `event_id UUID`, `received_at`, `from_seq BIGINT`, `to_seq BIGINT`, `item_count INT CHECK (item_count BETWEEN 1 AND 500)`, `closing BOOLEAN`, `chain_head CHAR(64) NULL`, `completed_at`. Index `(designation_id, to_seq)`. Evidence for closure; informational for idempotency (items are the idempotent unit).

## M8-5 columns on `checkin_records` (ADD COLUMN only)
`source VARCHAR(16) NULL CHECK (source IS NULL OR source IN ('ONLINE','OFFLINE_SYNC'))`, `offline_seq BIGINT NULL`, `designation_id UUID NULL`, `certificate_id UUID NULL`, `sync_batch_id UUID NULL`. Index: **unique `(designation_id, offline_seq) WHERE offline_seq IS NOT NULL`**; non-unique `(designation_id)` for watermark queries.
- Existing rows: all new columns stay **NULL** ("channel unknown/legacy"). Never back-filled to `ONLINE` (cannot be proven); reports treat NULL as unknown.
- Append-only audit preserved: the migration adds columns, updates no row.
- PostgreSQL: nullable ADD COLUMN without default is metadata-only; new indexes are over empty/NULL data (cheap). `idx_checkin_records_*` creation inside Flyway's transaction is acceptable at current volumes (retained fingerprint: 10 rows at last measurement); at larger volumes use a separate non-transactional step - noted for ops.

## M8-6 `checkin_devices.legacy_offline_unresolved`
`ALTER TABLE checkin_devices ADD COLUMN legacy_offline_unresolved BOOLEAN NOT NULL DEFAULT TRUE; ALTER TABLE ... ALTER COLUMN legacy_offline_unresolved SET DEFAULT FALSE;` => every **existing** device row reads TRUE (metadata-only, no rewrite), every later device FALSE. A legacy device leaves the state only through an `M8-3` closure row (CESSATION). Rationale: pre-B08 devices could admit offline with no authority check (F8-01), so their uncertainty is unresolved by construction; this encodes D-15 without time-based heuristics. Global devices (`event_id IS NULL`) are excluded in the D-15 query as today.

## Preflight queries (read-only; to run in Phase 02 only)
```
SELECT max(version) FROM flyway_schema_history WHERE success;              -- next number
SELECT count(*), count(*) FILTER (WHERE event_id IS NULL) FROM checkin_devices;
SELECT device_id, count(*) FROM checkin_devices GROUP BY 1 HAVING count(*) > 1;   -- must be 0
SELECT count(*) FROM checkin_records WHERE source IS NOT NULL;               -- column absent before: expect error/0
SELECT md5(string_agg(id::text||outcome||coalesce(ticket_id::text,''), ',' ORDER BY id)) FROM checkin_records;  -- before/after fingerprint
SELECT count(*) FROM information_schema.tables WHERE table_name LIKE 'checkin_offline%';   -- expect 0
```
## Backup and restoration plan
1. Before apply: logical dump (`pg_dump -Fc`) of `checkin_devices`, `checkin_records`, `flyway_schema_history`, plus full DB dump per `docs/postgres-migration.md` for any shared environment; record sha256 of the dump.
2. Apply in a **scratch database restored from that dump first**; only then the Development database, with before/after fingerprints (counts + md5 above).
3. Rollback is forward-only: restore the dump into a **new** database/volume and re-point; never delete a Docker volume or reset a database without explicit request and identified data (AGENTS.md).
## Migration test plan
`MigrationM8IT`: (a) empty -> latest; (b) schema-at-V(prev) with seeded devices/records -> apply: row counts and md5 unchanged, existing devices read `legacy_offline_unresolved=TRUE`, new devices FALSE, `source` NULL everywhere; (c) constraint probes: second open designation rejected (23505), CLOSED without `closed_at` rejected, CESSATION closure without reference rejected, device of another event rejected by composite FK, duplicate `(designation_id, offline_seq)` rejected; (d) idempotent Flyway re-run no-op; (e) existing-volume scenario (Docker volume at previous version) in Phase 02 with TL authorisation. All **NOT_EXECUTED**.
