-- Stable account id of the revoker, added next to the email-based revoked_by (V20) once Identity issues uid / returns the account id.
-- V20 is left byte-for-byte as it is: it was never committed or applied outside disposable test databases, but a forward-only
-- additive migration is correct whether or not any environment has already applied it.
-- Nullable: pre-existing rows and revocations made without a verified id stay NULL (unknown) and are never back-filled from email.
ALTER TABLE checkin_devices ADD COLUMN revoked_by_user_id UUID;

ALTER TABLE checkin_devices ADD CONSTRAINT chk_checkin_devices_revoked_by_user_id CHECK (status = 'REVOKED' OR revoked_by_user_id IS NULL);
