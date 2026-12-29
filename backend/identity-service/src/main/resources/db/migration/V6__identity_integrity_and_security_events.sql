-- F-ID-01 remediation (forward-only, idempotent).
-- V4_identity_integrity.sql and V5_security_events.sql use a single underscore, so Flyway ignores them ("did not follow the filename
-- convention") and a database built by Flyway never received users.password_throttle_until, admin_user_audit or security_event.
-- Those two files stay untouched (renaming an applied or ignored migration would change history/checksums). This migration creates the
-- same objects only when they are missing, so it is safe for: a clean install, a database that only ever ran V1, and a database where
-- the V4/V5 statements were applied by hand. If an object already exists with a different shape the migration fails loudly instead of
-- hiding the divergence.

-- precondition: the table the column is added to must exist (V1)
DO $$
BEGIN
    IF to_regclass('public.users') IS NULL THEN
        RAISE EXCEPTION 'V6 precondition failed: table users does not exist';
    END IF;
END
$$;

-- precondition: pre-existing tables must have the expected columns
DO $$
DECLARE
    missing TEXT;
BEGIN
    IF to_regclass('public.admin_user_audit') IS NOT NULL THEN
        SELECT string_agg(c, ', ') INTO missing
          FROM unnest(ARRAY['id', 'actor_email', 'target_user_id', 'action', 'before_role_set', 'after_role_set', 'before_status', 'after_status', 'created_at']) AS c
         WHERE NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'admin_user_audit' AND column_name = c);
        IF missing IS NOT NULL THEN
            RAISE EXCEPTION 'V6 precondition failed: admin_user_audit exists but lacks columns: %', missing;
        END IF;
    END IF;
    IF to_regclass('public.security_event') IS NOT NULL THEN
        SELECT string_agg(c, ', ') INTO missing
          FROM unnest(ARRAY['id', 'event_type', 'subject_email', 'actor_user_id', 'source_ip', 'detail', 'created_at']) AS c
         WHERE NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'security_event' AND column_name = c);
        IF missing IS NOT NULL THEN
            RAISE EXCEPTION 'V6 precondition failed: security_event exists but lacks columns: %', missing;
        END IF;
    END IF;
END
$$;

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS password_throttle_until TIMESTAMP;

CREATE TABLE IF NOT EXISTS admin_user_audit (
    id BIGSERIAL PRIMARY KEY,
    actor_email VARCHAR(255),
    target_user_id UUID NOT NULL,
    action VARCHAR(30) NOT NULL,
    before_role_set TEXT,
    after_role_set TEXT,
    before_status VARCHAR(20),
    after_status VARCHAR(20),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_admin_user_audit_target_created
    ON admin_user_audit (target_user_id, created_at);

CREATE TABLE IF NOT EXISTS security_event (
    id BIGSERIAL PRIMARY KEY,
    event_type VARCHAR(50) NOT NULL,
    subject_email VARCHAR(255),
    actor_user_id UUID,
    source_ip VARCHAR(64),
    detail TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_security_event_type_created
    ON security_event (event_type, created_at);
