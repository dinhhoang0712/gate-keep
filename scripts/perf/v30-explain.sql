-- PERF-02 / V30 evidence. ONLY for the isolated perf database (eh-b14): it inserts and removes synthetic rows labelled holder_name='v30-synth'.
-- Usage: docker exec -i b14-postgres psql -U postgres -d ticketing_platform -f - < scripts/perf/v30-explain.sql
\set ON_ERROR_STOP on
\timing on
\echo '== 1. synthetic data: 500 000 tickets, 5 000 owners x 100 (status VOID: no counter/quota invariant is touched)'
INSERT INTO tickets (ticket_id, ticket_type_id, event_id, holder_name, status, valid_from, valid_until, owner_email, root_ticket_id, created_at)
SELECT u, (SELECT ticket_type_id FROM ticket_types LIMIT 1), (SELECT event_id FROM events LIMIT 1), 'v30-synth', 'VOID', now(), now() + interval '30 days',
       'v30-owner-' || (g % 5000) || '@perf.invalid', u, now() - (g || ' seconds')::interval
FROM (SELECT g, gen_random_uuid() AS u FROM generate_series(1, 500000) g) s;
ANALYZE tickets;
SELECT count(*) AS tickets_total, pg_size_pretty(pg_table_size('tickets')) AS table_size FROM tickets;

\echo '== 2. BEFORE: drop idx_tickets_owner_upper, run the Hibernate query shape (IgnoreCase = upper(col) = upper(?))'
DROP INDEX idx_tickets_owner_upper;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT * FROM tickets WHERE upper(owner_email) = upper('V30-Owner-42@perf.invalid') ORDER BY created_at DESC OFFSET 0 ROWS FETCH FIRST 20 ROWS ONLY;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT count(*) FROM tickets WHERE upper(owner_email) = upper('V30-Owner-42@perf.invalid');

\echo '== 3. index build cost (a plain CREATE INDEX takes a SHARE lock: INSERT/UPDATE/DELETE on tickets wait for its duration)'
CREATE INDEX idx_tickets_owner_upper ON tickets (upper(owner_email), created_at DESC);
ANALYZE tickets;
SELECT pg_size_pretty(pg_relation_size('idx_tickets_owner_upper')) AS index_size, pg_size_pretty(pg_relation_size('idx_tickets_owner')) AS existing_owner_index_size;

\echo '== 4. AFTER'
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT * FROM tickets WHERE upper(owner_email) = upper('V30-Owner-42@perf.invalid') ORDER BY created_at DESC OFFSET 0 ROWS FETCH FIRST 20 ROWS ONLY;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT count(*) FROM tickets WHERE upper(owner_email) = upper('V30-Owner-42@perf.invalid');

\echo '== 5. write cost: 100 000 inserts WITH the index'
INSERT INTO tickets (ticket_id, ticket_type_id, event_id, holder_name, status, valid_from, valid_until, owner_email, root_ticket_id)
SELECT u, (SELECT ticket_type_id FROM ticket_types LIMIT 1), (SELECT event_id FROM events LIMIT 1), 'v30-synth', 'VOID', now(), now(), 'v30-w-' || (g % 5000) || '@perf.invalid', u
FROM (SELECT g, gen_random_uuid() AS u FROM generate_series(1, 100000) g) s;
\echo '== 5b. the same 100 000 inserts WITHOUT the index'
DROP INDEX idx_tickets_owner_upper;
INSERT INTO tickets (ticket_id, ticket_type_id, event_id, holder_name, status, valid_from, valid_until, owner_email, root_ticket_id)
SELECT u, (SELECT ticket_type_id FROM ticket_types LIMIT 1), (SELECT event_id FROM events LIMIT 1), 'v30-synth', 'VOID', now(), now(), 'v30-w-' || (g % 5000) || '@perf.invalid', u
FROM (SELECT g, gen_random_uuid() AS u FROM generate_series(1, 100000) g) s;

\echo '== 6. restore exactly the migration state and remove every synthetic row'
CREATE INDEX idx_tickets_owner_upper ON tickets (upper(owner_email), created_at DESC);
DELETE FROM tickets WHERE holder_name = 'v30-synth';
VACUUM ANALYZE tickets;
SELECT count(*) AS synthetic_rows_left FROM tickets WHERE holder_name = 'v30-synth';
