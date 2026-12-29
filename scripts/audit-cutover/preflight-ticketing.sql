-- BATCH-12B read-only preflight: ticketing database. Runs inside a READ ONLY transaction; it cannot change anything.
\set ON_ERROR_STOP on
BEGIN READ ONLY;
SET LOCAL statement_timeout = '20s';
SET LOCAL lock_timeout = '2s';
SET LOCAL idle_in_transaction_session_timeout = '60s';
\echo '== 1 session and clock'
SHOW transaction_read_only;
SHOW timezone;
\echo '== 2 flyway history (compare with the expected list in the runbook)'
SELECT installed_rank, version, description, success, checksum FROM flyway_schema_history ORDER BY installed_rank LIMIT 500;
\echo '== 3 source inventory (retained as authoritative business data; imported as audit projections only)'
SELECT 'checkin_records' AS source, outcome, count(*) AS rows, min(created_at) AS first_at, max(created_at) AS last_at FROM checkin_records GROUP BY outcome ORDER BY outcome;
SELECT 'checkin_devices' AS source, status, count(*) AS rows, count(revoked_at) AS revoked FROM checkin_devices GROUP BY status ORDER BY status;
SELECT 'payment_dispositions' AS source, count(*) AS rows FROM payment_dispositions;
SELECT 'payment_financial_cases' AS source, count(*) AS rows FROM payment_financial_cases;
\echo '== 4 central audit objects already present? (expected absent before the audit migrations)'
SELECT to_regclass('public.audit_source_event') AS audit_source_event, to_regclass('public.audit_delivery_state') AS audit_delivery_state;
\echo '== 5 financial baseline (every figure must be identical after cutover)'
SELECT 'payment_requests' AS t, status, count(*) AS rows FROM payment_requests GROUP BY status ORDER BY status;
SELECT 'payment_provider_events' AS t, count(*) FROM payment_provider_events;
SELECT 'voided_tickets' AS t, count(*) FROM voided_tickets;
SELECT 'tickets' AS t, status, count(*) FROM tickets GROUP BY status ORDER BY status;
\echo '== 9 database, schema, ownership and role inventory (catalog metadata only; no password material is read)'
SELECT current_database() AS db, pg_catalog.pg_get_userbyid(datdba) AS owner, pg_encoding_to_char(encoding) AS encoding, version() AS server_version FROM pg_database WHERE datname = current_database();
SELECT nspname AS schema, pg_catalog.pg_get_userbyid(nspowner) AS owner FROM pg_namespace WHERE nspname NOT LIKE 'pg\_%' AND nspname <> 'information_schema' ORDER BY 1;
SELECT schemaname, tableowner AS owner, count(*) AS tables FROM pg_tables WHERE schemaname = 'public' GROUP BY 1, 2 ORDER BY 1, 2;
SELECT c.relname AS table_name, c.reltuples::bigint AS approx_rows FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' AND c.relkind = 'r' ORDER BY 1 LIMIT 200;
SELECT rolname, rolsuper, rolcreatedb, rolcreaterole, rolcanlogin, rolconnlimit FROM pg_roles WHERE rolname !~ '^pg_' ORDER BY 1 LIMIT 100;
SELECT r.rolname AS member, g.rolname AS member_of FROM pg_auth_members m JOIN pg_roles r ON r.oid = m.member JOIN pg_roles g ON g.oid = m.roleid WHERE r.rolname !~ '^pg_' ORDER BY 1, 2 LIMIT 100;
SELECT event_object_table AS table_name, trigger_name FROM information_schema.triggers WHERE trigger_schema = 'public' GROUP BY 1, 2 ORDER BY 1, 2 LIMIT 100;
ROLLBACK;
