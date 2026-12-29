# 14 - Migration Proposal (NOT created, NOT applied)

Latest applied migration: **V17** (checksum 532635762 per BATCH-05 handoff). V1-V17 immutable. Proposal: **V18__ticket_lineage_integrity.sql**, forward-only, subject to DEC-B06-07 and Technical Lead approval. Follow `docs/postgres-migration.md`.

| Aspect | Proposal |
|---|---|
| Justification | F6-06: lineage rules enforced only by application locks |
| Tables | `tickets` only |
| Changes | `root_ticket_id UUID` (backfill = `ticket_id` for source<>'TRANSFER', walk for TRANSFER); partial `UNIQUE INDEX ... (transferred_from) WHERE transferred_from IS NOT NULL`; `CHECK (transfer_count >= 0)`; `CHECK ((source='TRANSFER') = (transferred_from IS NOT NULL))` (verify GUEST/PURCHASE rows first); optional `CHECK (transfer_count <= 50)` sanity only (the business max of 2 stays configurable, so it is NOT a DB constraint) |
| Existing data | 753 tickets, 0 TRANSFER -> backfill trivial on this DB; other environments need the preflight |
| Preflight guards | abort if any `transferred_from` has >1 child, any TRANSFER row lacks parent, parent missing, `transfer_count` negative, source/parent inconsistent (same pattern as V14/V16/V17 guard ITs) |
| Index justification | partial unique doubles as parent->child lookup |
| Transaction | single transaction; index creation not CONCURRENTLY (small table) |
| History | no rows modified except `root_ticket_id` backfill |
| Backup/restore | `pg_dump` of ticketing_platform before apply; restore drill on a copy (RPO/RTO per PD-10); Docker volume impact checked against `docs/postgres-migration.md` |
| Tests | MigrationV18GuardIT (preflight failures), apply-on-copy-of-current-DB, TC-DB-LIN-01..06, checksum check for V1-V17 |
| Not proposed | new tables, new statuses, FK on `transferred_from` (decide with C option), changes to payment tables |
