-- BATCH-03 / WP03-02: event lifecycle integrity (cancel metadata, category default, status/window/price constraints).
-- Applied history before this file: V1..V13.
-- Forward-only. Guard-and-fail: abort on incompatible legacy data, never rewrite financial data.

DO $guard$
DECLARE n bigint;
BEGIN
  SELECT count(*) INTO n FROM events WHERE status NOT IN ('DRAFT','PUBLISHED','CANCELLED','COMPLETED');
  IF n > 0 THEN RAISE EXCEPTION 'BATCH-03 guard: % event(s) with unsupported status', n; END IF;
  SELECT count(*) INTO n FROM events WHERE category IS NOT NULL
     AND category NOT IN ('MUSIC','SPORTS','SEMINAR','ARTS','COMMUNITY','OTHER');
  IF n > 0 THEN RAISE EXCEPTION 'BATCH-03 guard: % event(s) with unsupported category', n; END IF;
  SELECT count(*) INTO n FROM events WHERE ends_at <= starts_at;
  IF n > 0 THEN RAISE EXCEPTION 'BATCH-03 guard: % event(s) with ends_at <= starts_at', n; END IF;
  SELECT count(*) INTO n FROM ticket_types WHERE price_cents < 0;
  IF n > 0 THEN RAISE EXCEPTION 'BATCH-03 guard: % ticket type(s) with negative price', n; END IF;
  SELECT count(*) INTO n FROM ticket_types WHERE valid_until <= valid_from;
  IF n > 0 THEN RAISE EXCEPTION 'BATCH-03 guard: % ticket type(s) with an empty validity window', n; END IF;
END
$guard$;

ALTER TABLE events
  ADD COLUMN cancelled_at  timestamptz,
  ADD COLUMN cancel_reason varchar(500),
  ADD COLUMN cancelled_by  varchar(255);

-- Only NULL -> OTHER (PD-14 default). Affected ids and original values are recorded in the migration evidence artifact beforehand.
UPDATE events SET category = 'OTHER' WHERE category IS NULL;
ALTER TABLE events ALTER COLUMN category SET DEFAULT 'OTHER', ALTER COLUMN category SET NOT NULL;

ALTER TABLE events
  ADD CONSTRAINT chk_events_status   CHECK (status IN ('DRAFT','PUBLISHED','CANCELLED','COMPLETED')),
  ADD CONSTRAINT chk_events_category CHECK (category IN ('MUSIC','SPORTS','SEMINAR','ARTS','COMMUNITY','OTHER')),
  ADD CONSTRAINT chk_events_window   CHECK (ends_at > starts_at),
  -- negative direction only: legacy CANCELLED rows keep NULL metadata (never fabricated)
  ADD CONSTRAINT chk_events_cancel_metadata CHECK (status = 'CANCELLED'
      OR (cancelled_at IS NULL AND cancel_reason IS NULL AND cancelled_by IS NULL));

-- Fully validated (NOT VALID rejected, F03-30): the guard above proves no legacy violator exists.
ALTER TABLE ticket_types ALTER COLUMN name TYPE varchar(120);
ALTER TABLE ticket_types
  ADD CONSTRAINT chk_ticket_types_price  CHECK (price_cents >= 0),
  ADD CONSTRAINT chk_ticket_types_window CHECK (valid_until > valid_from);

CREATE INDEX idx_events_organizer_lower ON events (lower(organizer_id));
