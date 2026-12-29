-- BATCH-10 WP10-02: optional Idempotency-Key for POST /api/manage/events/{id}/guests.
-- (event_id, idempotency_key) is claimed inside the invite transaction, so concurrent retries serialise on the primary key:
-- the loser waits for the winner, then replays the winner's tickets. A different request body under the same key is refused.
CREATE TABLE guest_invite_requests (
    event_id            UUID         NOT NULL REFERENCES events (event_id),
    idempotency_key     VARCHAR(64)  NOT NULL,
    request_fingerprint CHAR(64)     NOT NULL,
    ticket_ids          UUID[]       NOT NULL DEFAULT '{}',
    created_by          VARCHAR(255),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (event_id, idempotency_key)
);
