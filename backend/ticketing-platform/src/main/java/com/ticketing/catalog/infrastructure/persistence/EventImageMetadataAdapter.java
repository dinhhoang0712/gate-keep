package com.ticketing.catalog.infrastructure.persistence;

import com.ticketing.catalog.application.port.EventImageMetadataPort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Each call is its own short statement: no business transaction (and no lock) spans an object-storage call. */
@Repository
@RequiredArgsConstructor
public class EventImageMetadataAdapter implements EventImageMetadataPort {

    private static final String COLUMNS = "image_id, status, content_type, bucket, object_key, thumbnail_object_key, size_bytes, sha256, thumbnail_size_bytes, thumbnail_sha256";
    private static final RowMapper<Record> MAPPER = (rs, i) -> new Record(
            rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
            (Long) rs.getObject(7), rs.getString(8), (Long) rs.getObject(9), rs.getString(10));
    private final JdbcTemplate jdbc;

    @Override
    public void insertPending(UUID imageId, String bucket, String objectKey, String thumbnailObjectKey, String originalFilename, String uploadedBy) {
        jdbc.update("INSERT INTO event_images(image_id, content_type, status, bucket, object_key, thumbnail_object_key, original_filename, uploaded_by) "
                + "VALUES (?, 'image/jpeg', 'PENDING', ?, ?, ?, ?, ?)", imageId, bucket, objectKey, thumbnailObjectKey, originalFilename, uploadedBy);
    }

    @Override
    public void markReady(UUID imageId, long sizeBytes, String sha256, long thumbnailSizeBytes, String thumbnailSha256) {
        int n = jdbc.update("UPDATE event_images SET status='READY', size_bytes=?, sha256=?, thumbnail_size_bytes=?, thumbnail_sha256=?, updated_at=CURRENT_TIMESTAMP "
                + "WHERE image_id=? AND status='PENDING'", sizeBytes, sha256, thumbnailSizeBytes, thumbnailSha256, imageId);
        if (n != 1) throw new IllegalStateException("Image metadata is no longer pending");
    }

    @Override
    public void markFailed(UUID imageId) {
        jdbc.update("UPDATE event_images SET status='FAILED', updated_at=CURRENT_TIMESTAMP WHERE image_id=? AND status='PENDING'", imageId);
    }

    @Override
    public Optional<Record> find(UUID imageId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM event_images WHERE image_id=?", MAPPER, imageId).stream().findFirst();
    }

    @Override
    public Optional<byte[]> findLegacyContent(UUID imageId) {
        return jdbc.query("SELECT content FROM event_images WHERE image_id=? AND status='LEGACY'", (rs, i) -> rs.getBytes(1), imageId).stream().findFirst();
    }

    @Override
    public List<Record> findUnfinishedOlderThan(Instant cutoff, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM event_images WHERE status IN ('PENDING','FAILED') AND created_at < ? ORDER BY created_at LIMIT ?",
                MAPPER, Timestamp.from(cutoff), limit);
    }

    @Override
    public boolean deleteIfUnfinished(UUID imageId) {
        return jdbc.update("DELETE FROM event_images WHERE image_id=? AND status IN ('PENDING','FAILED')", imageId) == 1;
    }
}
