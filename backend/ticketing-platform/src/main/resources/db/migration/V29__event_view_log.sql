-- BATCH-11 (FR-RPT-04 / FR-RPT-05, BRule-029, PD-14): a view is identified by a client-generated viewId, deduplicated per event, so a
-- retry of the same view is not counted twice, and each view keeps its time so analytics can report views per local day.
-- Additive: event_views (the running total) is untouched; views recorded without a viewId (legacy clients) still only bump the total.
-- No personal data: only the opaque viewId and the instant.
CREATE TABLE event_view_log (
    event_id  UUID        NOT NULL REFERENCES events (event_id),
    view_id   UUID        NOT NULL,
    viewed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (event_id, view_id)
);
CREATE INDEX idx_event_view_log_event_time ON event_view_log (event_id, viewed_at);
