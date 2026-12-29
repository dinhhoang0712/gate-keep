-- AUTH-4 read-only inventory of the legacy ticketing audit sources. Counts only; no row content. Timestamps are TIMESTAMPTZ: no time-zone question exists here.
\set ON_ERROR_STOP on
BEGIN READ ONLY;
SET LOCAL statement_timeout = '30s';
\echo '## checkin_records by outcome and by origin (historical = created before the AUTH-3 cutover 2026-12-16 17:00 UTC)'
SELECT outcome, count(*) FILTER (WHERE created_at < '2026-12-16 17:00+00') AS historical, count(*) FILTER (WHERE created_at >= '2026-12-16 17:00+00') AS after_auth3 FROM checkin_records GROUP BY 1 ORDER BY 1;
\echo '## checkin_records: range, null/duplicate keys'
SELECT min(created_at), max(created_at), count(*) FILTER (WHERE created_at IS NULL) AS null_time, count(*) - count(DISTINCT id) AS dup_ids FROM checkin_records;
\echo '## checkin_devices by status (events = registration + each revocation)'
SELECT status, count(*) FILTER (WHERE created_at < '2026-12-16 17:00+00') AS historical, count(*) FILTER (WHERE created_at >= '2026-12-16 17:00+00') AS after_auth3, count(*) FILTER (WHERE revoked_at IS NOT NULL) AS with_revocation FROM checkin_devices GROUP BY 1 ORDER BY 1;
SELECT count(*) FILTER (WHERE created_at < '2026-12-16 17:00+00') + count(*) FILTER (WHERE revoked_at IS NOT NULL AND created_at < '2026-12-16 17:00+00') AS historical_device_events FROM checkin_devices;
\echo '## payment_dispositions by action'
SELECT action, count(*) FROM payment_dispositions GROUP BY 1 ORDER BY 1;
\echo '## source ledger overlap by legacy_source (live events that reference a legacy row)'
SELECT envelope->'metadata'->>'legacy_source' AS legacy_source, count(*) FROM audit_source_event WHERE envelope->'metadata' ? 'legacy_id' GROUP BY 1;
\echo '## historical import markers in the ledger (must be 0 before AUTH-5)'
SELECT count(*) FROM audit_source_event WHERE envelope->'metadata' ? 'historical_import';
\echo '## business-only tables NOT imported (financial baseline, unchanged)'
SELECT 'payment_requests', count(*) FROM payment_requests UNION ALL SELECT 'payment_financial_cases', count(*) FROM payment_financial_cases UNION ALL SELECT 'payment_provider_events', count(*) FROM payment_provider_events UNION ALL SELECT 'voided_tickets', count(*) FROM voided_tickets UNION ALL SELECT 'tickets', count(*) FROM tickets;
\echo '## ledger totals'
SELECT count(*), min(source_seq), max(source_seq) FROM audit_source_event;
ROLLBACK;
