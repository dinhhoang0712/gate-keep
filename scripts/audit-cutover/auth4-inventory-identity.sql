-- AUTH-4 read-only inventory of the legacy identity audit tables (run through scripts/audit-cutover/auth4-inventory.sh). Counts only; no row content.
-- ANCHOR_END: last identity outbox publication that was matched 768/768 against the Kafka CreateTime under UTC (AUTH-1 evidence). Rows after it have no time-zone evidence.
\set ON_ERROR_STOP on
BEGIN READ ONLY;
SET LOCAL statement_timeout = '30s';
\echo '## admin_user_audit by action'
SELECT action, count(*) FROM admin_user_audit GROUP BY 1 ORDER BY 1;
\echo '## admin_user_audit: rows with a live (post-AUTH-3) equivalent, orphan targets, null time/actor'
SELECT count(*) FILTER (WHERE created_at IS NULL) AS null_time, count(*) FILTER (WHERE actor_email IS NULL OR actor_email = '') AS no_actor_email,
       count(*) FILTER (WHERE target_user_id IS NULL) AS no_target, count(*) FILTER (WHERE target_user_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM users u WHERE u.id = target_user_id)) AS orphan_target,
       count(DISTINCT lower(actor_email)) AS distinct_actor_emails FROM admin_user_audit;
\echo '## admin_user_audit time range and anchor split (anchor end 2026-12-11 13:01:49)'
SELECT min(created_at), max(created_at), count(*) FILTER (WHERE created_at <= '2026-12-11 13:01:49') AS anchored, count(*) FILTER (WHERE created_at > '2026-12-11 13:01:49' AND created_at < '2026-12-16 00:00') AS unanchored_historical,
       count(*) FILTER (WHERE created_at >= '2026-12-16 00:00') AS written_after_auth3 FROM admin_user_audit;
\echo '## security_event by type'
SELECT event_type, count(*) FROM security_event GROUP BY 1 ORDER BY 1;
\echo '## security_event anchor split / null subject'
SELECT min(created_at), max(created_at), count(*) FILTER (WHERE created_at <= '2026-12-11 13:01:49') AS anchored, count(*) FILTER (WHERE created_at > '2026-12-11 13:01:49' AND created_at < '2026-12-16 00:00') AS unanchored_historical,
       count(*) FILTER (WHERE created_at >= '2026-12-16 00:00') AS written_after_auth3, count(*) FILTER (WHERE actor_user_id IS NULL) AS no_subject FROM security_event;
\echo '## source ledger (live) overlap: events that reference a legacy row'
SELECT envelope->'metadata'->>'legacy_source' AS legacy_source, count(*) FROM audit_source_event WHERE envelope->'metadata' ? 'legacy_id' GROUP BY 1;
\echo '## source ledger: historical import markers present (must be 0 before AUTH-5)'
SELECT count(*) FROM audit_source_event WHERE envelope->'metadata' ? 'historical_import';
\echo '## ledger totals'
SELECT count(*), min(source_seq), max(source_seq) FROM audit_source_event;
ROLLBACK;
