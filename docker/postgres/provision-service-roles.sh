#!/bin/sh
# BATCH-12 WP12-09 - idempotent PostgreSQL provisioning of the per-service roles and of the audit_service database.
# Works on a NEW volume (after docker/postgres/init.sql) and on an EXISTING volume (init.sql never re-runs there). Safe to run on every
# `docker compose up`: nothing is dropped, no data is touched, existing ownership is kept (no REASSIGN). Passwords come from the environment
# only and are (re)applied on every run, so rotating a value in .env and re-running is the rotation procedure.
#
# Role model (migration owner  !=  runtime):
#   identity_service    owner/migration role identity_app (legacy name, keeps owning every existing object)  runtime role identity_runtime
#   ticketing_platform  owner/migration role ticketing_app                                                   runtime role ticketing_runtime
#   audit_service       owner/migration role audit_migrator                                                  runtime role audit_app, audit_readonly (SELECT)
# A runtime role owns nothing, cannot run DDL, and has no UPDATE/DELETE/TRUNCATE on the append-only source ledger (audit_source_event).
set -eu

export PGHOST="${PGHOST:-postgres}"
export PGUSER="${PGUSER:-postgres}"
: "${PGPASSWORD:?PGPASSWORD is not set}"
for v in IDENTITY_RUNTIME_DB_PASSWORD TICKETING_RUNTIME_DB_PASSWORD AUDIT_MIGRATOR_DB_PASSWORD AUDIT_APP_DB_PASSWORD AUDIT_READONLY_DB_PASSWORD; do
  eval "x=\${$v:-}"
  [ -n "$x" ] || { echo "ERROR: $v is not set" >&2; exit 1; }
done

psql -X -q -v ON_ERROR_STOP=1 -d postgres \
  -v pw_identity_runtime="$IDENTITY_RUNTIME_DB_PASSWORD" -v pw_ticketing_runtime="$TICKETING_RUNTIME_DB_PASSWORD" \
  -v pw_audit_migrator="$AUDIT_MIGRATOR_DB_PASSWORD" -v pw_audit_app="$AUDIT_APP_DB_PASSWORD" -v pw_audit_readonly="$AUDIT_READONLY_DB_PASSWORD" <<'SQL'
-- roles: created when missing, password always re-applied
SELECT format('CREATE ROLE %I LOGIN', r) FROM (VALUES ('identity_runtime'), ('ticketing_runtime'), ('audit_migrator'), ('audit_app'), ('audit_readonly')) v(r)
 WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = r) \gexec
SELECT format('ALTER ROLE %I PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE', 'identity_runtime', :'pw_identity_runtime') \gexec
SELECT format('ALTER ROLE %I PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE', 'ticketing_runtime', :'pw_ticketing_runtime') \gexec
SELECT format('ALTER ROLE %I PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE', 'audit_migrator', :'pw_audit_migrator') \gexec
SELECT format('ALTER ROLE %I PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE', 'audit_app', :'pw_audit_app') \gexec
SELECT format('ALTER ROLE %I PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE', 'audit_readonly', :'pw_audit_readonly') \gexec
SELECT 'CREATE ROLE audit_maint NOLOGIN' WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'audit_maint') \gexec

-- the audit database (new volume or existing volume)
SELECT 'CREATE DATABASE audit_service OWNER audit_migrator' WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'audit_service') \gexec

REVOKE CONNECT ON DATABASE audit_service FROM PUBLIC;
GRANT CONNECT ON DATABASE audit_service TO audit_migrator, audit_app, audit_readonly;
-- the runtime roles may connect to their service database and nowhere else
REVOKE CONNECT ON DATABASE identity_service FROM PUBLIC;
GRANT CONNECT ON DATABASE identity_service TO identity_app, identity_runtime;
REVOKE CONNECT ON DATABASE ticketing_platform FROM PUBLIC;
GRANT CONNECT ON DATABASE ticketing_platform TO ticketing_app, ticketing_runtime;
SQL

# audit_service: the migrator owns the schema; nobody else may create objects in it. (Table grants for audit_app/audit_readonly are applied by the
# service's own Flyway migrations, V2+, which run as audit_migrator.)
psql -X -q -v ON_ERROR_STOP=1 -d audit_service <<'SQL'
REVOKE ALL ON SCHEMA public FROM PUBLIC;
ALTER SCHEMA public OWNER TO audit_migrator;
GRANT USAGE ON SCHEMA public TO audit_app, audit_readonly;
SQL

# identity_service / ticketing_platform: runtime role = DML only; the ledger is INSERT/SELECT only.
grant_runtime() { # database owner-role runtime-role
  psql -X -q -v ON_ERROR_STOP=1 -d "$1" -v owner="$2" -v rt="$3" <<'SQL'
GRANT USAGE ON SCHEMA public TO :"rt";
REVOKE CREATE ON SCHEMA public FROM :"rt";
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO :"rt";
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO :"rt";
-- objects the migration owner creates LATER (Flyway) are usable by the runtime role without another provisioning run
ALTER DEFAULT PRIVILEGES FOR ROLE :"owner" IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO :"rt";
ALTER DEFAULT PRIVILEGES FOR ROLE :"owner" IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO :"rt";
-- append-only protections that must hold from the first second (V8/V23 repeat them inside the schema history)
SELECT format('REVOKE ALL ON %I FROM %I', 'flyway_schema_history', :'rt') WHERE to_regclass('public.flyway_schema_history') IS NOT NULL \gexec
SELECT format('REVOKE ALL ON audit_source_event FROM %I', :'rt') WHERE to_regclass('public.audit_source_event') IS NOT NULL \gexec
SELECT format('GRANT SELECT, INSERT ON audit_source_event TO %I', :'rt') WHERE to_regclass('public.audit_source_event') IS NOT NULL \gexec
SELECT format('REVOKE DELETE, TRUNCATE ON audit_delivery_state FROM %I', :'rt') WHERE to_regclass('public.audit_delivery_state') IS NOT NULL \gexec
SQL
}
grant_runtime identity_service identity_app identity_runtime
grant_runtime ticketing_platform ticketing_app ticketing_runtime

echo "database roles provisioned"
