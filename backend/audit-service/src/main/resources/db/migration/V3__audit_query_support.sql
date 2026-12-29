-- BATCH-12 WP12-08: query/export support. NOT applied to any shared Development database by this change (greenfield audit database).
-- 1) A dedicated sequence gives the audit service's own SELF events (AUDIT_SENSITIVE_READ / AUDIT_REPLAY_REQUESTED / AUDIT_EXPORT_CREATED, source 'audit-service')
--    a unique source_seq without max()+1 races.
CREATE SEQUENCE audit_self_event_seq AS BIGINT START WITH 1 INCREMENT BY 1 NO CYCLE;

-- 2) Keyset-friendly indexes for the filters of GET /api/admin/audit/events (all end in the keyset order occurred_at DESC, event_id DESC).
CREATE INDEX idx_audit_events_source_time  ON audit_events (source_service, occurred_at DESC, event_id DESC);
CREATE INDEX idx_audit_events_domain_time  ON audit_events (domain, occurred_at DESC, event_id DESC);
CREATE INDEX idx_audit_events_outcome_time ON audit_events (outcome, occurred_at DESC, event_id DESC);
-- the existing resource/action/actor/scope indexes lack the event_id tie-breaker; a keyset over them still seeks on occurred_at.

-- 3) Operator views of reconciliation (open discrepancies) and ingestion failures.
CREATE INDEX idx_reconciliation_items_open ON audit_reconciliation_items (source_service, kind, item_id DESC) WHERE closed_at IS NULL;
CREATE INDEX idx_reconciliation_items_listing ON audit_reconciliation_items (item_id DESC);
CREATE INDEX idx_ingestion_failures_listing ON audit_ingestion_failures (failure_id DESC);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'audit_app') THEN
        GRANT USAGE ON SEQUENCE audit_self_event_seq TO audit_app;
    END IF;
END
$$;
