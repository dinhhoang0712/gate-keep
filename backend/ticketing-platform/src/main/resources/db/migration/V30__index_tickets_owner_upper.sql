-- PERF-02 (BATCH-14): "my tickets" filters with upper(owner_email) = upper(?) (Spring Data IgnoreCase). Without a matching
-- expression index every call walked the whole (owner_email, created_at) index; cost grew with the number of tickets.
CREATE INDEX idx_tickets_owner_upper ON tickets (upper(owner_email), created_at DESC);
