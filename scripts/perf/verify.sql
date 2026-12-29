-- Business invariants; every row must report 0 violations. Run against the perf database ticketing_platform.
SELECT 'oversell: physical tickets above quota' AS invariant, count(*) AS violations FROM (
  SELECT tt.ticket_type_id FROM ticket_types tt JOIN tickets t USING (ticket_type_id)
  WHERE t.status IN ('RESERVED','ISSUED') GROUP BY tt.ticket_type_id, tt.quota HAVING count(*) > tt.quota) x
UNION ALL SELECT 'counter drift: issued+reserved differs from tickets', count(*) FROM (
  SELECT tt.ticket_type_id FROM ticket_types tt LEFT JOIN tickets t ON t.ticket_type_id = tt.ticket_type_id AND t.status IN ('RESERVED','ISSUED')
  GROUP BY tt.ticket_type_id, tt.issued_count, tt.reserved_count HAVING count(t.ticket_id) <> tt.issued_count + tt.reserved_count) x
UNION ALL SELECT 'ticket admitted more than max_entries', count(*) FROM (
  SELECT c.ticket_id FROM checkin_records c JOIN tickets t USING (ticket_id)
  WHERE c.outcome = 'ACCEPTED' GROUP BY c.ticket_id, t.max_entries HAVING count(*) > t.max_entries) x
UNION ALL SELECT 'more than one payment per reservation', count(*) FROM (
  SELECT reservation_id FROM payment_requests GROUP BY reservation_id HAVING count(*) > 1) x
UNION ALL SELECT 'completed payment without issued ticket', count(*) FROM payment_requests p
  WHERE p.status = 'COMPLETED' AND NOT EXISTS (SELECT 1 FROM tickets t WHERE t.reservation_id = p.reservation_id AND t.status = 'ISSUED')
UNION ALL SELECT 'duplicate idempotency key', count(*) FROM (
  SELECT idempotency_key FROM checkin_records GROUP BY idempotency_key HAVING count(*) > 1) x;
