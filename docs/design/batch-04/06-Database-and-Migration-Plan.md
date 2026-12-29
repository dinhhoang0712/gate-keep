# BATCH-04 — V16 Migration Plan

File: `backend/ticketing-platform/src/main/resources/db/migration/V16__reservation_inventory_integrity.sql` (V1–V15 untouched; V14/V15 immutable).

Guard-and-fail (aborts, changes nothing, no history row) on: negative `ticket_types.issued_count`; `tickets.status` outside `RESERVED/ISSUED/CANCELLED/VOID/REFUNDED/TRANSFERRED`; negative `tickets.price_cents`; any `ticket_types.reserved_count` that differs from the number of RESERVED tickets of that type.

Then (fully validated, no `NOT VALID`): `chk_ticket_types_issued_nonneg`, `chk_tickets_status`, `chk_tickets_price`; partial indexes `idx_tickets_reserved_owner (lower(owner_email))`, `idx_tickets_reserved_expiry`, `idx_tickets_reserved_id` (all `WHERE status = 'RESERVED'`).

`issued_count` is a cumulative history counter (D-04) and is deliberately **not** reconciled to currently ISSUED tickets. No historical row is rewritten.

Verification: `MigrationV16GuardIT` (isolated PostgreSQL 16 containers, one database per scenario): 4 guard-failure cases + 1 consistent-data case incl. idempotent re-run. Main database: **not touched in Stage A**. Stage B requires a read-only preflight, a verified backup and an identified application process before V16 is applied through Flyway.
