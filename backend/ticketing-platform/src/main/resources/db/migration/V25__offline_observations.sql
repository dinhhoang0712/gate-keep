-- BATCH-08 Sync v2: durable offline observations and batch identities (docs/qa/batch-08/sync-contract-v2-frozen.json).
-- An observation is a CLIENT CLAIM. It is never an admission and never creates a checkin_records row by itself:
-- only a PROVISIONAL_ADMIT is handed to the Admission Engine, and its authoritative result is linked via checkin_record_id.
CREATE TABLE offline_sync_batches (
    batch_id        UUID PRIMARY KEY,
    designation_id  UUID        NOT NULL REFERENCES offline_designations (designation_id),
    device_id       UUID        NOT NULL REFERENCES checkin_devices (device_id),
    items_digest    VARCHAR(64) NOT NULL,
    item_count      INTEGER     NOT NULL CHECK (item_count BETWEEN 1 AND 500),
    closing         BOOLEAN     NOT NULL DEFAULT FALSE,
    first_received_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE offline_observations (
    id                  BIGSERIAL PRIMARY KEY,
    idempotency_key     UUID         NOT NULL,
    designation_id      UUID         NOT NULL REFERENCES offline_designations (designation_id),
    device_id           UUID         NOT NULL REFERENCES checkin_devices (device_id),
    event_id            UUID         NOT NULL,
    authority_epoch     INTEGER      NOT NULL CHECK (authority_epoch >= 1),
    offline_seq         BIGINT       NOT NULL CHECK (offline_seq >= 1),
    kind                VARCHAR(16)  NOT NULL CHECK (kind IN ('ADMISSION', 'OBSERVATION')),
    local_decision      VARCHAR(20)  NOT NULL CHECK (local_decision IN ('PROVISIONAL_ADMIT', 'PROVISIONAL_DENY', 'NO_DECISION')),
    local_reason        VARCHAR(40),
    request_fingerprint VARCHAR(64)  NOT NULL,
    ticket_id           UUID,
    client_checkin_at   TIMESTAMPTZ  NOT NULL,
    server_received_at  TIMESTAMPTZ  NOT NULL,
    batch_id            UUID         NOT NULL REFERENCES offline_sync_batches (batch_id),
    -- RECORDED = stored as a client claim; otherwise the Admission Engine outcome that was authoritative for this item.
    authoritative_outcome VARCHAR(30) NOT NULL,
    checkin_record_id   BIGINT       REFERENCES checkin_records (id),
    CONSTRAINT uq_offline_observation_key UNIQUE (idempotency_key),
    CONSTRAINT uq_offline_observation_seq UNIQUE (designation_id, offline_seq)
);
CREATE INDEX idx_offline_observations_event ON offline_observations (event_id, offline_seq);
