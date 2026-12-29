-- BATCH-12B read-only preflight: identity database. Runs inside a READ ONLY transaction; it cannot change anything.
\set ON_ERROR_STOP on
BEGIN READ ONLY;
SET LOCAL statement_timeout = '20s';
SET LOCAL lock_timeout = '2s';
SET LOCAL idle_in_transaction_session_timeout = '60s';
\echo '== 1 session and clock'
SHOW transaction_read_only;
SHOW timezone;
SELECT now() AS server_now, current_setting('TimeZone') AS pg_timezone;
\echo '== 2 flyway history (compare with the expected list in the runbook)'
SELECT installed_rank, version, description, success, checksum FROM flyway_schema_history ORDER BY installed_rank LIMIT 500;
\echo '== 3 legacy audit tables: column types (TIMESTAMP without zone => the source time zone must be evidenced)'
SELECT table_name, column_name, data_type FROM information_schema.columns
 WHERE table_schema = 'public' AND table_name IN ('admin_user_audit', 'security_event') AND column_name = 'created_at' ORDER BY 1;
\echo '== 4 source inventory'
SELECT 'admin_user_audit' AS source, action, count(*) AS rows, min(created_at) AS first_at, max(created_at) AS last_at FROM admin_user_audit GROUP BY action ORDER BY action;
SELECT 'security_event' AS source, event_type, count(*) AS rows, min(created_at) AS first_at, max(created_at) AS last_at FROM security_event GROUP BY event_type ORDER BY event_type;
\echo '== 5 expected eligible rows (upper bound; the tool dry-run is authoritative)'
SELECT 'admin_user_audit STATUS/ROLES with target and time' AS what, count(*) FROM admin_user_audit WHERE action IN ('STATUS', 'ROLES') AND target_user_id IS NOT NULL AND created_at IS NOT NULL;
SELECT 'security_event lockout/throttle with subject' AS what, count(*) FROM security_event WHERE event_type IN ('ACCOUNT_LOCKOUT', 'FINAL_ADMIN_PASSWORD_THROTTLE') AND actor_user_id IS NOT NULL AND created_at IS NOT NULL;
\echo '== 6 central audit objects already present? (expected absent before the audit migrations)'
SELECT to_regclass('public.audit_source_event') AS audit_source_event, to_regclass('public.audit_delivery_state') AS audit_delivery_state;
\echo '== 7 business baseline (must be identical after cutover)'
SELECT 'users' AS t, count(*) FROM users;
SELECT 'users by status' AS t, status, count(*) FROM users GROUP BY status ORDER BY status;
\echo '== 8 existing audit or identity roles (names only)'
SELECT rolname FROM pg_roles WHERE rolname ~ '^(audit_|identity_)' ORDER BY 1;
\echo '== 9 database, schema, ownership and role inventory (catalog metadata only; no password material is read)'
SELECT current_database() AS db, pg_catalog.pg_get_userbyid(datdba) AS owner, pg_encoding_to_char(encoding) AS encoding, version() AS server_version FROM pg_database WHERE datname = current_database();
SELECT nspname AS schema, pg_catalog.pg_get_userbyid(nspowner) AS owner FROM pg_namespace WHERE nspname NOT LIKE 'pg\_%' AND nspname <> 'information_schema' ORDER BY 1;
SELECT schemaname, tableowner AS owner, count(*) AS tables FROM pg_tables WHERE schemaname = 'public' GROUP BY 1, 2 ORDER BY 1, 2;
SELECT c.relname AS table_name, c.reltuples::bigint AS approx_rows FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' AND c.relkind = 'r' ORDER BY 1 LIMIT 200;
SELECT rolname, rolsuper, rolcreatedb, rolcreaterole, rolcanlogin, rolconnlimit FROM pg_roles WHERE rolname !~ '^pg_' ORDER BY 1 LIMIT 100;
SELECT r.rolname AS member, g.rolname AS member_of FROM pg_auth_members m JOIN pg_roles r ON r.oid = m.member JOIN pg_roles g ON g.oid = m.roleid WHERE r.rolname !~ '^pg_' ORDER BY 1, 2 LIMIT 100;
SELECT event_object_table AS table_name, trigger_name FROM information_schema.triggers WHERE trigger_schema = 'public' GROUP BY 1, 2 ORDER BY 1, 2 LIMIT 100;
ROLLBACK;
