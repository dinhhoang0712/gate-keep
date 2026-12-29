-- BATCH-12 WP12-02: privilege matrix (doc 16, D-A10). Roles are created by provisioning (scripts/postgres/01-audit-roles.sql),
-- never by a migration. Grants are applied only to roles that exist so the migration also runs on a fresh single-role database.
-- audit_migrator : owner, DDL (Flyway only)
-- audit_app      : the one runtime role
-- audit_maint    : reserved, NO data privileges in the MVP (no deletion exists, D-A08)
-- audit_readonly : SELECT only
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'audit_app') THEN
        GRANT USAGE ON SCHEMA public TO audit_app;
        GRANT SELECT, INSERT ON audit_events TO audit_app;
        GRANT SELECT, INSERT ON audit_ingestion_failures TO audit_app;
        GRANT UPDATE (occurrences, last_seen_at, resolved_at, resolved_by, resolution_note) ON audit_ingestion_failures TO audit_app;
        GRANT SELECT, INSERT, UPDATE ON audit_source_checkpoints TO audit_app;
        GRANT SELECT, INSERT, UPDATE ON audit_reconciliation_runs TO audit_app;
        GRANT SELECT, INSERT ON audit_reconciliation_items TO audit_app;
        GRANT UPDATE (closed_at, detail) ON audit_reconciliation_items TO audit_app;
        GRANT USAGE ON SEQUENCE audit_ingestion_failures_failure_id_seq, audit_reconciliation_items_item_id_seq TO audit_app;
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'audit_readonly') THEN
        GRANT USAGE ON SCHEMA public TO audit_readonly;
        GRANT SELECT ON audit_events, audit_ingestion_failures, audit_source_checkpoints, audit_reconciliation_runs, audit_reconciliation_items TO audit_readonly;
    END IF;
END
$$;
