-- BATCH-12 WP12-09: the source audit ledger is append-only for the RUNTIME role by PRIVILEGE (the V-ledger triggers stay as a second layer).
-- The runtime role (ticketing_runtime) does not own the table and may only INSERT and SELECT ledger rows; it can update delivery bookkeeping
-- but never delete it. Applied only where that role exists (the compose/production provisioning); a database provisioned with a single
-- owner role (tests, legacy volumes before provisioning) is unaffected. Idempotent.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ticketing_runtime') THEN
        REVOKE ALL ON audit_source_event FROM ticketing_runtime;
        GRANT SELECT, INSERT ON audit_source_event TO ticketing_runtime;
        REVOKE DELETE, TRUNCATE ON audit_delivery_state FROM ticketing_runtime;
    END IF;
END
$$;
