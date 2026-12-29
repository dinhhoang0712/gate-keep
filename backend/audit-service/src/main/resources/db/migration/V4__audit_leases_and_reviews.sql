-- BATCH-12 WP12-09: (1) PostgreSQL-backed leases for multi-instance coordination of reconciliation, replay and export;
-- (2) append-only discrepancy reviews (investigation / acknowledgement with a justification). A review never changes, closes or deletes the
-- reconciliation item or any audit event: the original evidence stays exactly as detected.
-- Not applied to any shared Development database without a reviewed deployment preflight.

-- A lease is a row. Ownership is decided by the database clock (never an instance clock); every takeover increments `fence`, so a stale
-- worker (one that lost its lease while paused) can be recognised and refused when it tries to finish.
CREATE TABLE audit_leases (
    scope       VARCHAR(100) PRIMARY KEY,
    owner       VARCHAR(120) NOT NULL,
    fence       BIGINT       NOT NULL CHECK (fence >= 1),
    acquired_at TIMESTAMPTZ  NOT NULL,
    lease_until TIMESTAMPTZ  NOT NULL
);

CREATE TABLE audit_discrepancy_reviews (
    review_id        UUID PRIMARY KEY,
    item_id          BIGINT       NOT NULL REFERENCES audit_reconciliation_items (item_id),
    status           VARCHAR(20)  NOT NULL CHECK (status IN ('INVESTIGATING', 'ACKNOWLEDGED')),
    justification    VARCHAR(1000) NOT NULL CHECK (char_length(btrim(justification)) >= 10),
    reviewer_user_id UUID         NOT NULL,
    reviewed_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_discrepancy_reviews_item ON audit_discrepancy_reviews (item_id, reviewed_at DESC);

-- Append-only, also against the owner's accidental UPDATE/DELETE (second layer; the first layer is that the runtime role has no such privilege).
CREATE FUNCTION audit_review_reject_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'audit_discrepancy_reviews is append-only' USING ERRCODE = 'restrict_violation';
END
$$;
CREATE TRIGGER trg_audit_review_no_update_delete BEFORE UPDATE OR DELETE ON audit_discrepancy_reviews
    FOR EACH ROW EXECUTE FUNCTION audit_review_reject_mutation();
CREATE TRIGGER trg_audit_review_no_truncate BEFORE TRUNCATE ON audit_discrepancy_reviews
    FOR EACH STATEMENT EXECUTE FUNCTION audit_review_reject_mutation();

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'audit_app') THEN
        GRANT SELECT, INSERT, UPDATE ON audit_leases TO audit_app;
        GRANT SELECT, INSERT ON audit_discrepancy_reviews TO audit_app;
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'audit_readonly') THEN
        GRANT SELECT ON audit_leases, audit_discrepancy_reviews TO audit_readonly;
    END IF;
END
$$;
