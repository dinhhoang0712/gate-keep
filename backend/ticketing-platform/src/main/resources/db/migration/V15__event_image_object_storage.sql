-- BATCH-03 WP03-ST01: image bytes move to S3-compatible object storage; PostgreSQL keeps the metadata.
-- Additive and forward-only. Existing rows keep their BYTEA content and stay servable (status LEGACY); the BYTEA column is
-- NOT dropped here (physical removal needs a separate, verified cleanup authorization).

ALTER TABLE event_images ALTER COLUMN content DROP NOT NULL;

ALTER TABLE event_images ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'LEGACY';
ALTER TABLE event_images ADD COLUMN bucket VARCHAR(63);
ALTER TABLE event_images ADD COLUMN object_key VARCHAR(255);
ALTER TABLE event_images ADD COLUMN thumbnail_object_key VARCHAR(255);
ALTER TABLE event_images ADD COLUMN size_bytes BIGINT;
ALTER TABLE event_images ADD COLUMN thumbnail_size_bytes BIGINT;
ALTER TABLE event_images ADD COLUMN sha256 CHAR(64);
ALTER TABLE event_images ADD COLUMN thumbnail_sha256 CHAR(64);
ALTER TABLE event_images ADD COLUMN original_filename VARCHAR(255);
ALTER TABLE event_images ADD COLUMN uploaded_by VARCHAR(255);
ALTER TABLE event_images ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE event_images ADD CONSTRAINT chk_event_images_status
    CHECK (status IN ('LEGACY', 'PENDING', 'READY', 'FAILED'));
ALTER TABLE event_images ADD CONSTRAINT chk_event_images_storage
    CHECK ((status = 'LEGACY' AND content IS NOT NULL)
        OR (status <> 'LEGACY' AND content IS NULL AND bucket IS NOT NULL AND object_key IS NOT NULL));
ALTER TABLE event_images ADD CONSTRAINT chk_event_images_ready
    CHECK (status <> 'READY' OR (size_bytes > 0 AND sha256 IS NOT NULL AND thumbnail_object_key IS NOT NULL
                                 AND thumbnail_size_bytes > 0 AND thumbnail_sha256 IS NOT NULL));

-- Orphan tracking: rows that never reached READY are found by status + age.
CREATE INDEX idx_event_images_unfinished ON event_images (created_at) WHERE status IN ('PENDING', 'FAILED');
