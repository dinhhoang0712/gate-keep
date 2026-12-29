-- BATCH-12 WP12-05A: Ticketing audit source ledger (doc 27). Additive and forward-only: it touches no existing table. V21 was the highest
-- Ticketing migration when this was written. checkin_records, payment_dispositions, payment_provider_events, voided_tickets,
-- payment_financial_cases and outbox_events stay exactly as they are (legacy evidence until BATCH-12B decides otherwise).

-- IMMUTABLE: one row per audit fact; the complete envelope (including its fingerprint) is stored exactly as published.
CREATE TABLE audit_source_event (
    source_seq     BIGSERIAL    PRIMARY KEY,            -- discovery order only; NOT commit order; gaps are legal
    event_id       UUID         NOT NULL UNIQUE,        -- random, or name-based for unique state transitions (second insert is a no-op)
    schema_version VARCHAR(8)   NOT NULL,
    fingerprint    CHAR(64)     NOT NULL CHECK (fingerprint ~ '^[0-9a-f]{64}$'),
    envelope       JSONB        NOT NULL,
    occurred_at    TIMESTAMPTZ  NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE FUNCTION audit_source_event_reject_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'audit_source_event is append-only (% on %)', TG_OP, TG_TABLE_NAME USING ERRCODE = 'restrict_violation';
END;
$$;

CREATE TRIGGER trg_audit_source_event_no_update_delete BEFORE UPDATE OR DELETE ON audit_source_event
    FOR EACH ROW EXECUTE FUNCTION audit_source_event_reject_mutation();
CREATE TRIGGER trg_audit_source_event_no_truncate BEFORE TRUNCATE ON audit_source_event
    FOR EACH STATEMENT EXECUTE FUNCTION audit_source_event_reject_mutation();

-- MUTABLE: delivery bookkeeping only. PUBLISHED rows are kept (retention decision D-A08); the partial index keeps the hot set small.
CREATE TABLE audit_delivery_state (
    event_id         UUID        PRIMARY KEY REFERENCES audit_source_event (event_id),
    status           VARCHAR(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'CLAIMED', 'PUBLISHED')),
    claim_owner      VARCHAR(64),
    claim_token      UUID,
    lease_expires_at TIMESTAMPTZ,
    attempts         INT         NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_error       VARCHAR(200),
    published_at     TIMESTAMPTZ,
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_audit_delivery_claim_shape CHECK ((status = 'CLAIMED') = (claim_token IS NOT NULL AND lease_expires_at IS NOT NULL)),
    CONSTRAINT chk_audit_delivery_published CHECK ((status = 'PUBLISHED') = (published_at IS NOT NULL))
);

CREATE INDEX idx_audit_delivery_open ON audit_delivery_state (next_attempt_at) WHERE status <> 'PUBLISHED';
