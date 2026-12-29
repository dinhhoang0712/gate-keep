-- BATCH-07 closure (OI revoked_by): durable actor of the ACTIVE -> REVOKED transition.
-- Additive and nullable: devices revoked before this migration keep NULL = actor unknown (never back-filled or guessed).
-- The value is the verified-JWT subject (email, same convention as created_by); no stable user id exists in the token yet.
ALTER TABLE checkin_devices ADD COLUMN revoked_by VARCHAR(255);

-- Only a revoked device may carry a revocation actor.
ALTER TABLE checkin_devices ADD CONSTRAINT chk_checkin_devices_revoked_by CHECK (status = 'REVOKED' OR revoked_by IS NULL);
