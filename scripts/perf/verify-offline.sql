-- Offline sync invariants for the S4 run (database ticketing_platform). violations must be 0 on every row.
SELECT 'ticket admitted more than max_entries (online+offline)' AS invariant, count(*) AS violations FROM (
  SELECT c.ticket_id FROM checkin_records c JOIN tickets t USING (ticket_id)
  WHERE c.outcome = 'ACCEPTED' GROUP BY c.ticket_id, t.max_entries HAVING count(*) > t.max_entries) x
UNION ALL SELECT 'observation whose designation event differs from its event', count(*) FROM offline_observations o
  JOIN offline_designations d USING (designation_id) WHERE d.event_id <> o.event_id
UNION ALL SELECT 'ADMISSION observation tied to a ticket of another event', count(*) FROM offline_observations o
  JOIN tickets t ON t.ticket_id = o.ticket_id WHERE t.event_id <> o.event_id
UNION ALL SELECT 'duplicate idempotency key in checkin_records', count(*) FROM (
  SELECT idempotency_key FROM checkin_records GROUP BY 1 HAVING count(*) > 1) x;
-- Distribution (informational, not an invariant):
SELECT authoritative_outcome, kind, local_decision, count(*) FROM offline_observations GROUP BY 1,2,3 ORDER BY 4 DESC;
SELECT 'designations ACTIVE', count(*) FROM offline_designations WHERE state = 'ACTIVE';
SELECT 'sync batches', count(*) FROM offline_sync_batches;
