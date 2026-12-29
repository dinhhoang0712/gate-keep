-- BATCH-12 WP12-02: central audit schema (database audit_service). Five REQUIRED_MVP tables (docs 04/05).
-- audit_events is append-only: row and TRUNCATE triggers reject every mutation, even by the table owner.

CREATE FUNCTION audit_reject_mutation() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% is append-only: % rejected', TG_TABLE_NAME, TG_OP USING ERRCODE = 'restrict_violation';
END
$$;

CREATE TABLE audit_events (
    event_id           UUID         PRIMARY KEY,
    schema_version     VARCHAR(8)   NOT NULL,
    source_service     VARCHAR(40)  NOT NULL CHECK (source_service IN ('identity-service', 'ticketing-platform', 'audit-service')),
    source_seq         BIGINT,
    domain             VARCHAR(20)  NOT NULL CHECK (domain IN ('IDENTITY', 'CATALOG', 'PAYMENT', 'CHECKIN', 'OFFLINE', 'AUDIT', 'REPORTING')),
    actor_type         VARCHAR(20)  NOT NULL CHECK (actor_type IN ('USER', 'DEVICE', 'SYSTEM', 'UNAUTHENTICATED')),
    actor_id           VARCHAR(128),
    actor_roles        TEXT[],
    role_source        VARCHAR(20)  NOT NULL CHECK (role_source IN ('SERVER_RESOLVED', 'NONE')),
    action             VARCHAR(64)  NOT NULL CHECK (action ~ '^[A-Z][A-Z0-9_]{2,63}$'),
    resource_type      VARCHAR(40)  NOT NULL,
    resource_id        VARCHAR(128),
    scope_event_id     UUID,
    outcome            VARCHAR(12)  NOT NULL CHECK (outcome IN ('SUCCESS', 'FAILURE', 'DENIED', 'OBSERVED')),
    reason_code        VARCHAR(64),
    occurred_at        TIMESTAMPTZ  NOT NULL,
    client_observed_at TIMESTAMPTZ,
    correlation_id     VARCHAR(64),
    causation_id       UUID,
    request_id         VARCHAR(64),
    before_state       JSONB,
    after_state        JSONB,
    metadata           JSONB,
    fingerprint        CHAR(64)     NOT NULL CHECK (fingerprint ~ '^[0-9a-f]{64}$'),
    origin             VARCHAR(10)  NOT NULL DEFAULT 'LIVE' CHECK (origin IN ('LIVE', 'IMPORTED')),
    ingested_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    kafka_topic        TEXT,
    kafka_partition    INT,
    kafka_offset       BIGINT,
    CONSTRAINT uq_audit_events_source_seq UNIQUE (source_service, source_seq),
    CONSTRAINT chk_audit_events_live_seq CHECK (origin = 'IMPORTED' OR source_seq IS NOT NULL)
);
CREATE INDEX idx_audit_events_time      ON audit_events (occurred_at DESC, event_id DESC);
CREATE INDEX idx_audit_events_actor     ON audit_events (actor_id, occurred_at DESC) WHERE actor_id IS NOT NULL;
CREATE INDEX idx_audit_events_resource  ON audit_events (resource_type, resource_id, occurred_at DESC);
CREATE INDEX idx_audit_events_action    ON audit_events (action, occurred_at DESC);
CREATE INDEX idx_audit_events_scope     ON audit_events (scope_event_id, occurred_at DESC) WHERE scope_event_id IS NOT NULL;
CREATE INDEX idx_audit_events_corr      ON audit_events (correlation_id) WHERE correlation_id IS NOT NULL;

CREATE TRIGGER trg_audit_events_no_update_delete BEFORE UPDATE OR DELETE ON audit_events
    FOR EACH ROW EXECUTE FUNCTION audit_reject_mutation();
CREATE TRIGGER trg_audit_events_no_truncate BEFORE TRUNCATE ON audit_events
    FOR EACH STATEMENT EXECUTE FUNCTION audit_reject_mutation();

-- Ingestion failures: sanitized evidence only. One row per (event_id, kind, incoming_fingerprint); repeated deliveries
-- aggregate into `occurrences` (E-14, TL-approved UNIQUE key). Only occurrences/last_seen_at and the three resolution
-- columns may change; rows are never deleted.
CREATE TABLE audit_ingestion_failures (
    failure_id           BIGSERIAL    PRIMARY KEY,
    kind                 VARCHAR(24)  NOT NULL CHECK (kind IN ('INVALID_SCHEMA', 'FORBIDDEN_FIELD', 'INTEGRITY_CONFLICT', 'SEQ_COLLISION',
                                                              'SOURCE_MISMATCH', 'UNEXPECTED_ERROR', 'DESERIALIZATION')),
    event_id             UUID,
    source_service       VARCHAR(40),
    reason_code          VARCHAR(64),
    incoming_fingerprint CHAR(64) CHECK (incoming_fingerprint ~ '^[0-9a-f]{64}$'),
    stored_fingerprint   CHAR(64) CHECK (stored_fingerprint ~ '^[0-9a-f]{64}$'),
    sanitized_evidence   JSONB,
    kafka_topic          TEXT,
    kafka_partition      INT,
    kafka_offset         BIGINT,
    occurrences          INT          NOT NULL DEFAULT 1 CHECK (occurrences >= 1),
    received_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_seen_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    resolved_at          TIMESTAMPTZ,
    resolved_by          VARCHAR(128),
    resolution_note      VARCHAR(500)
);
CREATE UNIQUE INDEX uq_ingestion_failure_event ON audit_ingestion_failures (event_id, kind, incoming_fingerprint) NULLS NOT DISTINCT
    WHERE event_id IS NOT NULL;
CREATE UNIQUE INDEX uq_ingestion_failure_kafka ON audit_ingestion_failures (kafka_topic, kafka_partition, kafka_offset, kind)
    WHERE event_id IS NULL AND kafka_topic IS NOT NULL;
CREATE INDEX idx_ingestion_failures_open ON audit_ingestion_failures (kind, received_at DESC) WHERE resolved_at IS NULL;

CREATE FUNCTION audit_failures_guard() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP <> 'UPDATE' THEN
        RAISE EXCEPTION 'audit_ingestion_failures rows are never deleted or truncated' USING ERRCODE = 'restrict_violation';
    END IF;
    IF (NEW.failure_id, NEW.kind, NEW.event_id, NEW.source_service, NEW.reason_code, NEW.incoming_fingerprint, NEW.stored_fingerprint,
        NEW.sanitized_evidence, NEW.kafka_topic, NEW.kafka_partition, NEW.kafka_offset, NEW.received_at)
       IS DISTINCT FROM
       (OLD.failure_id, OLD.kind, OLD.event_id, OLD.source_service, OLD.reason_code, OLD.incoming_fingerprint, OLD.stored_fingerprint,
        OLD.sanitized_evidence, OLD.kafka_topic, OLD.kafka_partition, OLD.kafka_offset, OLD.received_at) THEN
        RAISE EXCEPTION 'audit_ingestion_failures: only occurrences, last_seen_at and resolution columns may change' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.occurrences < OLD.occurrences THEN
        RAISE EXCEPTION 'audit_ingestion_failures.occurrences cannot decrease' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END
$$;
CREATE TRIGGER trg_audit_failures_update BEFORE UPDATE ON audit_ingestion_failures
    FOR EACH ROW EXECUTE FUNCTION audit_failures_guard();
CREATE TRIGGER trg_audit_failures_delete BEFORE DELETE ON audit_ingestion_failures
    FOR EACH ROW EXECUTE FUNCTION audit_failures_guard();
CREATE TRIGGER trg_audit_failures_truncate BEFORE TRUNCATE ON audit_ingestion_failures
    FOR EACH STATEMENT EXECUTE FUNCTION audit_failures_guard();

-- Informational reconciliation state (doc 28 section 7): never a correctness input.
CREATE TABLE audit_source_checkpoints (
    source_service           VARCHAR(40) PRIMARY KEY CHECK (source_service IN ('identity-service', 'ticketing-platform')),
    last_complete_run_id     UUID,
    last_complete_started_at TIMESTAMPTZ,
    source_event_count       BIGINT,
    central_event_count      BIGINT,
    open_discrepancies       INT         NOT NULL DEFAULT 0,
    updated_at               TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE audit_reconciliation_runs (
    run_id             UUID         PRIMARY KEY,
    source_service     VARCHAR(40)  NOT NULL CHECK (source_service IN ('identity-service', 'ticketing-platform')),
    status             VARCHAR(20)  NOT NULL CHECK (status IN ('RUNNING', 'COMPLETED', 'SOURCE_UNAVAILABLE', 'FAILED')),
    started_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    finished_at        TIMESTAMPTZ,
    source_count       BIGINT,
    matched_count      BIGINT,
    discrepancy_count  INT
);
CREATE INDEX idx_reconciliation_runs_source ON audit_reconciliation_runs (source_service, started_at DESC);

CREATE TABLE audit_reconciliation_items (
    item_id        BIGSERIAL    PRIMARY KEY,
    run_id         UUID         NOT NULL REFERENCES audit_reconciliation_runs (run_id),
    source_service VARCHAR(40)  NOT NULL CHECK (source_service IN ('identity-service', 'ticketing-platform')),
    event_id       UUID,
    kind           VARCHAR(24)  NOT NULL CHECK (kind IN ('NOT_YET_PUBLISHED', 'PUBLISHED_NOT_INGESTED', 'IN_DLT', 'MISSING_IN_CENTRAL',
                                                       'CONFLICT', 'SOURCE_UNAVAILABLE', 'ORPHAN_IN_CENTRAL')),
    detail         VARCHAR(200),
    opened_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    closed_at      TIMESTAMPTZ,
    CONSTRAINT chk_reconciliation_item_event CHECK (event_id IS NOT NULL OR kind = 'SOURCE_UNAVAILABLE')
);
-- one OPEN item per (source, event id, kind); an item is never closed by age (doc 28)
CREATE UNIQUE INDEX uq_reconciliation_open_item ON audit_reconciliation_items (source_service, event_id, kind) WHERE closed_at IS NULL AND event_id IS NOT NULL;
CREATE INDEX idx_reconciliation_items_run ON audit_reconciliation_items (run_id);
