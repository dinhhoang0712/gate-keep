-- BATCH-10: durable, retryable e-mail delivery state (FR-NTF-01 / FR-NTF-02, BRule-027, NFR-07).
-- The Kafka listener only INSERTs a row here (idempotent on dedup_key) and then acknowledges; a worker sends later, outside any
-- business transaction and without holding a DB lock while it talks to SMTP. Status meanings:
--   PENDING  waiting for (re)try      SENT     the SMTP provider ACCEPTED the message (not proof of inbox delivery)
--   FAILED   permanent / exhausted    UNKNOWN  retries exhausted after an ambiguous outcome (e.g. timeout after DATA)
--   SKIPPED  no longer eligible at send time (ticket not ISSUED, event cancelled, token past its lifetime)
-- Ticket QR codes are never copied here: they are read from tickets at send time. payload holds only template variables and is
-- cleared when the row reaches a terminal state (identity e-mails carry a raw single-use token until then).
CREATE TABLE notification_deliveries (
    delivery_id       UUID PRIMARY KEY,
    dedup_key         VARCHAR(200) NOT NULL,
    notification_type VARCHAR(40)  NOT NULL,
    recipient_email   VARCHAR(255) NOT NULL,
    event_id          UUID,
    ticket_id         UUID,
    payload           TEXT,
    status            VARCHAR(10)  NOT NULL DEFAULT 'PENDING',
    attempts          INT          NOT NULL DEFAULT 0,
    next_attempt_at   TIMESTAMPTZ  NOT NULL,
    lease_until       TIMESTAMPTZ,
    last_error_code   VARCHAR(30),
    last_error        VARCHAR(300),
    expires_at        TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    sent_at           TIMESTAMPTZ,
    CONSTRAINT uq_notification_dedup UNIQUE (dedup_key),
    CONSTRAINT chk_notification_status CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'UNKNOWN', 'SKIPPED')),
    CONSTRAINT chk_notification_attempts CHECK (attempts >= 0)
);
CREATE INDEX idx_notification_due ON notification_deliveries (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX idx_notification_sent_at ON notification_deliveries (sent_at) WHERE status = 'SENT';
CREATE INDEX idx_notification_event ON notification_deliveries (event_id);
