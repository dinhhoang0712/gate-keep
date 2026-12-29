-- BATCH-08 (Phase 04): offline check-in authority lifecycle and deny-list snapshots (D-B08-34, doc 35 s4).
-- Additive only: no existing table is altered. One designation per event may be non-CLOSED at a time (partial unique index).
CREATE TABLE offline_designations
(
    id                    BIGSERIAL PRIMARY KEY,
    designation_id        UUID         NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    event_id              UUID         NOT NULL,
    device_id             UUID         NOT NULL REFERENCES checkin_devices (device_id),
    -- fencing token: strictly increasing per event, assigned under the event admission gate
    authority_epoch       INTEGER      NOT NULL CHECK (authority_epoch >= 1),
    state                 VARCHAR(10)  NOT NULL CHECK (state IN ('GRANTED', 'ACTIVE', 'REVOKED', 'EXPIRED', 'CLOSED')),
    resolution            VARCHAR(10)  NOT NULL DEFAULT 'UNRESOLVED' CHECK (resolution IN ('UNRESOLVED', 'RECONCILED', 'CESSATION')),
    granted_by            VARCHAR(255) NOT NULL,
    granted_at            TIMESTAMPTZ  NOT NULL,
    activated_at          TIMESTAMPTZ,
    state_changed_at      TIMESTAMPTZ  NOT NULL,
    last_contact_at       TIMESTAMPTZ,
    lease_not_after       TIMESTAMPTZ,
    closed_at             TIMESTAMPTZ,
    closed_by             VARCHAR(255),
    closure_evidence_kind VARCHAR(2) CHECK (closure_evidence_kind IN ('E1', 'E2')),
    closure_evidence_ref  TEXT,
    CONSTRAINT uq_offline_designation_epoch UNIQUE (event_id, authority_epoch),
    -- non-CLOSED  <=> UNRESOLVED and no closure data; CLOSED <=> RECONCILED (E1) or CESSATION (E2) with evidence
    CONSTRAINT chk_offline_designation_resolution CHECK (
        (state <> 'CLOSED' AND resolution = 'UNRESOLVED' AND closure_evidence_kind IS NULL AND closed_at IS NULL)
        OR (state = 'CLOSED' AND closed_at IS NOT NULL
            AND ((resolution = 'RECONCILED' AND closure_evidence_kind = 'E1') OR (resolution = 'CESSATION' AND closure_evidence_kind = 'E2'))))
);
CREATE UNIQUE INDEX uq_offline_designation_open_event ON offline_designations (event_id) WHERE state <> 'CLOSED';
CREATE UNIQUE INDEX uq_offline_designation_open_device ON offline_designations (device_id) WHERE state <> 'CLOSED';

-- A snapshot is the deny list (tickets whose usage/ownership is held, voided, refunded or transferred) cut under the event
-- admission gate EXCLUSIVE, so every committed hold is in it and no in-flight hold commits during the cut.
CREATE TABLE offline_snapshots
(
    id             BIGSERIAL PRIMARY KEY,
    snapshot_id    UUID        NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    designation_id UUID        NOT NULL REFERENCES offline_designations (designation_id),
    version        INTEGER     NOT NULL CHECK (version >= 1),
    event_id       UUID        NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL,
    denied_count   INTEGER     NOT NULL CHECK (denied_count >= 0),
    deny_digest    CHAR(64)    NOT NULL,
    CONSTRAINT uq_offline_snapshot_version UNIQUE (designation_id, version)
);
CREATE TABLE offline_snapshot_denied
(
    snapshot_id UUID        NOT NULL REFERENCES offline_snapshots (snapshot_id),
    ticket_id   UUID        NOT NULL,
    reason      VARCHAR(40) NOT NULL,
    PRIMARY KEY (snapshot_id, ticket_id)
);
