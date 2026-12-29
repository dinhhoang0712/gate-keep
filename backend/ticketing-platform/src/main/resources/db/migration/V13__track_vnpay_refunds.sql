ALTER TABLE payment_requests
    ADD COLUMN refund_request_id UUID,
    ADD COLUMN refund_requested_at TIMESTAMPTZ,
    ADD COLUMN refund_rejected BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX idx_payment_outstanding_refunds ON payment_requests (refund_requested_at)
    WHERE refund_request_id IS NOT NULL AND NOT refund_rejected
        AND status IN ('COMPLETED', 'REFUND_REQUIRED');

INSERT INTO voided_tickets (ticket_id, reason, voided_at)
SELECT ticket_id, 'payment refunded', CURRENT_TIMESTAMP
FROM tickets
WHERE status = 'REFUNDED'
ON CONFLICT (ticket_id) DO NOTHING;
