# 05 - Database Integrity Audit (SOURCE: migrations V4, V7, V8, V13; no live queries)

| Table | Constraints / indexes | Assessment |
|---|---|---|
| checkin_devices | PK id; `device_id` UNIQUE; `api_key_hash` UNIQUE; label NOT NULL varchar(255); status varchar(20) **no CHECK**; `event_id` nullable **no FK**; created_by (V7) | no CHECK on status; no FK (events historical; acceptable); no revoked_by |
| checkin_records | PK id; `idempotency_key` NOT NULL **UNIQUE (global)**; partial unique `(ticket_id, entry_no) WHERE outcome='ACCEPTED'` (V8, replaced V4's per-ticket index); index `(event_id, outcome)`; no FK on ticket/device/event; outcome varchar(30) **no CHECK**; `entry_no` | final integrity for accepted admission is DB-enforced; idempotency scoping (F7-04); no index on `(device_id, idempotency_key)`; no ticket_id lookup index other than partial (count query uses it only for ACCEPTED) |
| voided_tickets | PK ticket_id; reason; voided_at | deny list; unrelated rows are inert (RETAINED manifest) |
Checks derived but not run: ACCEPTED duplicates `(ticket_id,entry_no)` impossible by index; rows with outcome ACCEPTED and entry_no NULL (V8 backfilled); orphan references (8 RETAINED).
Preflight SQL for the optional V19 is in 16. No V19 created or applied; V1-V18 untouched. No destructive cleanup is proposed (historical remediation stays BATCH-12).
