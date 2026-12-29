-- BATCH-06 (F6-06): ticket lineage integrity.
--
-- Lineage so far was two nullable columns (transferred_from, transfer_count) with no key, index or
-- constraint; "one replacement per ticket", "at most two transfers" and "one usable ticket per lineage"
-- were enforced only by application locks. This migration adds a lineage root and the structural
-- constraints the database CAN enforce, plus a trigger for the cross-row rules a CHECK cannot express.
--
-- Forward-only. No row is deleted; only the new root_ticket_id column is back-filled. Nothing about
-- payments, reservations, ownership, statuses or inventory is touched. Preflight guards abort the whole
-- migration (it runs in one transaction, so nothing is half-applied) on any incompatible legacy shape.

DO $$
DECLARE n bigint;
BEGIN
    SELECT count(*) INTO n FROM tickets WHERE transfer_count < 0 OR transfer_count > 2;
    IF n > 0 THEN RAISE EXCEPTION 'V18 preflight: % ticket(s) with transfer_count outside 0..2', n; END IF;

    SELECT count(*) INTO n FROM tickets WHERE transferred_from IS NULL AND (transfer_count <> 0 OR source = 'TRANSFER');
    IF n > 0 THEN RAISE EXCEPTION 'V18 preflight: % root-shaped ticket(s) with transfer_count<>0 or source=TRANSFER', n; END IF;

    SELECT count(*) INTO n FROM tickets WHERE transferred_from IS NOT NULL AND (source <> 'TRANSFER' OR transfer_count < 1 OR transferred_from = ticket_id);
    IF n > 0 THEN RAISE EXCEPTION 'V18 preflight: % replacement-shaped ticket(s) inconsistent (source/count/self reference)', n; END IF;

    SELECT count(*) INTO n FROM tickets c WHERE c.transferred_from IS NOT NULL AND NOT EXISTS (SELECT 1 FROM tickets p WHERE p.ticket_id = c.transferred_from);
    IF n > 0 THEN RAISE EXCEPTION 'V18 preflight: % ticket(s) reference a missing parent', n; END IF;

    SELECT count(*) INTO n FROM (SELECT transferred_from FROM tickets WHERE transferred_from IS NOT NULL GROUP BY transferred_from HAVING count(*) > 1) d;
    IF n > 0 THEN RAISE EXCEPTION 'V18 preflight: % parent ticket(s) have more than one replacement', n; END IF;

    SELECT count(*) INTO n FROM tickets c JOIN tickets p ON p.ticket_id = c.transferred_from
     WHERE c.transfer_count <> p.transfer_count + 1 OR c.event_id <> p.event_id OR c.ticket_type_id <> p.ticket_type_id
        OR c.reservation_id IS DISTINCT FROM p.reservation_id;
    IF n > 0 THEN RAISE EXCEPTION 'V18 preflight: % replacement(s) inconsistent with their parent (count/event/type/reservation)', n; END IF;
END $$;

ALTER TABLE tickets ADD COLUMN root_ticket_id UUID;

-- Originals are their own root; replacements inherit the root by walking the chain (depth is at most 2).
UPDATE tickets SET root_ticket_id = ticket_id WHERE transferred_from IS NULL;

WITH RECURSIVE chain AS (
    SELECT ticket_id, ticket_id AS root FROM tickets WHERE transferred_from IS NULL
    UNION ALL
    SELECT c.ticket_id, ch.root FROM tickets c JOIN chain ch ON c.transferred_from = ch.ticket_id
)
UPDATE tickets t SET root_ticket_id = chain.root FROM chain WHERE chain.ticket_id = t.ticket_id AND t.root_ticket_id IS NULL;

DO $$
DECLARE n bigint;
BEGIN
    SELECT count(*) INTO n FROM tickets WHERE root_ticket_id IS NULL;
    IF n > 0 THEN RAISE EXCEPTION 'V18 backfill: % ticket(s) could not be assigned a lineage root (cyclic or detached chain)', n; END IF;
END $$;

ALTER TABLE tickets ALTER COLUMN root_ticket_id SET NOT NULL;

-- Referential integrity inside the table (ticket_id is UNIQUE, so it is a valid FK target).
ALTER TABLE tickets ADD CONSTRAINT fk_tickets_root FOREIGN KEY (root_ticket_id) REFERENCES tickets (ticket_id);
ALTER TABLE tickets ADD CONSTRAINT fk_tickets_transferred_from FOREIGN KEY (transferred_from) REFERENCES tickets (ticket_id);

-- Row-local rules.
ALTER TABLE tickets ADD CONSTRAINT chk_tickets_lineage_shape CHECK (
    (transferred_from IS NULL AND transfer_count = 0 AND source <> 'TRANSFER' AND root_ticket_id = ticket_id)
    OR
    (transferred_from IS NOT NULL AND transfer_count BETWEEN 1 AND 2 AND source = 'TRANSFER'
        AND transferred_from <> ticket_id AND root_ticket_id <> ticket_id));

-- Cross-row rules a CHECK cannot express, enforced by the database itself:
--  * one predecessor has at most one replacement;
--  * a lineage has at most one ISSUED (currently usable) ticket.
CREATE UNIQUE INDEX uq_tickets_transferred_from ON tickets (transferred_from) WHERE transferred_from IS NOT NULL;
CREATE UNIQUE INDEX uq_tickets_one_issued_per_lineage ON tickets (root_ticket_id) WHERE status = 'ISSUED';
CREATE INDEX idx_tickets_root ON tickets (root_ticket_id);

-- Parent/child consistency on insert, and immutability of provenance afterwards.
CREATE FUNCTION tickets_lineage_guard() RETURNS trigger AS $$
DECLARE p tickets%ROWTYPE;
BEGIN
    IF TG_OP = 'INSERT' THEN
        -- An original ticket is its own root, whatever insert path created it (service, script or raw SQL).
        IF NEW.transferred_from IS NULL AND NEW.root_ticket_id IS NULL THEN
            NEW.root_ticket_id := NEW.ticket_id;
        END IF;
        IF NEW.transferred_from IS NOT NULL THEN
            SELECT * INTO p FROM tickets WHERE ticket_id = NEW.transferred_from;
            IF NOT FOUND THEN
                RAISE EXCEPTION 'ticket lineage: parent % does not exist', NEW.transferred_from USING ERRCODE = '23514';
            END IF;
            IF NEW.root_ticket_id <> p.root_ticket_id OR NEW.transfer_count <> p.transfer_count + 1
               OR NEW.event_id <> p.event_id OR NEW.ticket_type_id <> p.ticket_type_id
               OR NEW.reservation_id IS DISTINCT FROM p.reservation_id THEN
                RAISE EXCEPTION 'ticket lineage: replacement is inconsistent with its parent' USING ERRCODE = '23514';
            END IF;
        END IF;
        RETURN NEW;
    END IF;
    IF NEW.transferred_from IS DISTINCT FROM OLD.transferred_from OR NEW.root_ticket_id <> OLD.root_ticket_id
       OR NEW.transfer_count <> OLD.transfer_count OR NEW.source <> OLD.source
       OR NEW.reservation_id IS DISTINCT FROM OLD.reservation_id OR NEW.event_id <> OLD.event_id
       OR NEW.ticket_type_id <> OLD.ticket_type_id THEN
        RAISE EXCEPTION 'ticket lineage: provenance columns are immutable' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_tickets_lineage_guard BEFORE INSERT OR UPDATE ON tickets
    FOR EACH ROW EXECUTE FUNCTION tickets_lineage_guard();
