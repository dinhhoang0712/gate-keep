-- BATCH-04 / WP04-02: reservation & inventory integrity.
-- Applied history before this file: V1..V15 (V14, V15 are immutable).
-- Forward-only. Guard-and-fail: abort on incompatible legacy data; never rewrite tickets, prices or counters.
-- issued_count is a CUMULATIVE history counter (refund/void/transfer do not restore it, D-04): it is NOT
-- the number of currently ISSUED tickets and is deliberately not reconciled against tickets.

DO $guard$
DECLARE n bigint;
BEGIN
  SELECT count(*) INTO n FROM ticket_types WHERE issued_count < 0;
  IF n > 0 THEN RAISE EXCEPTION 'BATCH-04 guard: % ticket type(s) with negative issued_count', n; END IF;
  SELECT count(*) INTO n FROM tickets
     WHERE status NOT IN ('RESERVED','ISSUED','CANCELLED','VOID','REFUNDED','TRANSFERRED');
  IF n > 0 THEN RAISE EXCEPTION 'BATCH-04 guard: % ticket(s) with unsupported status', n; END IF;
  SELECT count(*) INTO n FROM tickets WHERE price_cents < 0;
  IF n > 0 THEN RAISE EXCEPTION 'BATCH-04 guard: % ticket(s) with negative price', n; END IF;
  -- reserved_count must equal the RESERVED tickets actually held for the type
  SELECT count(*) INTO n FROM ticket_types tt
     WHERE tt.reserved_count <> (SELECT count(*) FROM tickets t WHERE t.ticket_type_id = tt.ticket_type_id AND t.status = 'RESERVED');
  IF n > 0 THEN RAISE EXCEPTION 'BATCH-04 guard: % ticket type(s) whose reserved_count differs from their RESERVED tickets', n; END IF;
END
$guard$;

-- Fully validated (no NOT VALID): the guard above proves no legacy violator exists.
ALTER TABLE ticket_types
  ADD CONSTRAINT chk_ticket_types_issued_nonneg CHECK (issued_count >= 0);
ALTER TABLE tickets
  ADD CONSTRAINT chk_tickets_status CHECK (status IN ('RESERVED','ISSUED','CANCELLED','VOID','REFUNDED','TRANSFERRED')),
  ADD CONSTRAINT chk_tickets_price  CHECK (price_cents >= 0);

-- Account cap: physical RESERVED tickets per normalized owner (queried as lower(owner_email) = ?).
CREATE INDEX idx_tickets_reserved_owner ON tickets (lower(owner_email)) WHERE status = 'RESERVED';
-- Expiry sweep: lapsed holds, and keyset paging by ticket id for holds of cancelled events.
CREATE INDEX idx_tickets_reserved_expiry ON tickets (reservation_expires_at) WHERE status = 'RESERVED';
CREATE INDEX idx_tickets_reserved_id ON tickets (id) WHERE status = 'RESERVED';
