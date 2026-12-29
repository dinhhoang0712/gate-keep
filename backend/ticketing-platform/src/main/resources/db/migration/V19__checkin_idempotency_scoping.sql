-- BATCH-07 (D-B07-04, conditionally approved): admission request identity integrity.
-- 1. request_fingerprint: SHA-256 (hex) of the canonical logical scan request (device, QR payload, client time).
--    NULL for every historical row - fingerprints are never reconstructed or fabricated; legacy rows are compared on
--    device_id + client_checkin_at + ticket_id only (see SubmitCheckinApplicationService).
-- 2. Idempotency uniqueness no longer covers rejections produced BEFORE the device was authenticated (unknown or revoked
--    key): those rows are audit-only and must not occupy a request identity that a valid device may later use
--    (AC-CHK-08-03 / PD-13). Authenticated outcomes keep global (cross-device) uniqueness so reuse by another device is a
--    detectable conflict.
ALTER TABLE checkin_records ADD COLUMN request_fingerprint VARCHAR(64);

ALTER TABLE checkin_records DROP CONSTRAINT checkin_records_idempotency_key_key;

CREATE UNIQUE INDEX idx_checkin_records_key_authenticated ON checkin_records (idempotency_key)
    WHERE outcome NOT IN ('DEVICE_NOT_FOUND', 'DEVICE_REVOKED');

-- Lookup path for audit/forensics of unauthenticated attempts (non-unique).
CREATE INDEX idx_checkin_records_idempotency_key ON checkin_records (idempotency_key);
