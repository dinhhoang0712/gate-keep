-- BATCH-12 WP12-02: provisioning of the audit_service database roles (run once by a PostgreSQL superuser BEFORE the
-- service starts; the service never runs this). Replace the three __..._PASSWORD__ tokens from a secret source; never commit
-- real values. Safe to re-run: existing roles keep their password.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'audit_migrator') THEN
        CREATE ROLE audit_migrator LOGIN PASSWORD '__AUDIT_MIGRATOR_PASSWORD__';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'audit_app') THEN
        CREATE ROLE audit_app LOGIN PASSWORD '__AUDIT_APP_PASSWORD__';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'audit_readonly') THEN
        CREATE ROLE audit_readonly LOGIN PASSWORD '__AUDIT_READONLY_PASSWORD__';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'audit_maint') THEN
        CREATE ROLE audit_maint NOLOGIN;   -- reserved; holds no privileges in the MVP
    END IF;
END
$$;
-- CREATE DATABASE audit_service OWNER audit_migrator;   (run separately; cannot execute inside a DO block)
-- \c audit_service
-- REVOKE ALL ON SCHEMA public FROM PUBLIC; ALTER SCHEMA public OWNER TO audit_migrator;
