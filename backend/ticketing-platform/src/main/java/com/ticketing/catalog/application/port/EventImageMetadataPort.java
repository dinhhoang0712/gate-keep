package com.ticketing.catalog.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** PostgreSQL-side metadata of event images (the bytes live in object storage; LEGACY rows still hold BYTEA). */
public interface EventImageMetadataPort {

    record Record(UUID imageId, String status, String contentType, String bucket, String objectKey,
                  String thumbnailObjectKey, Long sizeBytes, String sha256, Long thumbnailSizeBytes, String thumbnailSha256) {
    }

    void insertPending(UUID imageId, String bucket, String objectKey, String thumbnailObjectKey, String originalFilename, String uploadedBy);

    void markReady(UUID imageId, long sizeBytes, String sha256, long thumbnailSizeBytes, String thumbnailSha256);

    void markFailed(UUID imageId);

    Optional<Record> find(UUID imageId);

    /** Bytes of a pre-V15 row; empty for rows stored in object storage. */
    Optional<byte[]> findLegacyContent(UUID imageId);

    /** PENDING or FAILED rows older than the cutoff, oldest first. Never returns READY or LEGACY rows. */
    List<Record> findUnfinishedOlderThan(Instant cutoff, int limit);

    /** Deletes the row only if it is still not READY (a late completion must win over cleanup). */
    boolean deleteIfUnfinished(UUID imageId);
}
