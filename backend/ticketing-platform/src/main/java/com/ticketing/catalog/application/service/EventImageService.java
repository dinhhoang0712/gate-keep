package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.EventImageMetadataPort;
import com.ticketing.shared.storage.ObjectNotFoundException;
import com.ticketing.shared.storage.ObjectStoragePort;
import com.ticketing.shared.storage.ObjectStorageUnavailableException;
import com.ticketing.shared.storage.StorageProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Event image upload/read on top of object storage + PostgreSQL metadata. Upload order (the two stores do not share a
 * transaction, and no database lock is held while talking to storage):
 * <ol>
 *   <li>validate + normalise (no I/O);</li>
 *   <li>insert a PENDING metadata row (durable orphan tracking);</li>
 *   <li>PUT banner and thumbnail under keys derived from the new UUID (idempotent; verified by HEAD);</li>
 *   <li>flip the row to READY. Only now is the URL returned.</li>
 * </ol>
 * A storage failure marks the row FAILED, best-effort deletes the objects and surfaces as 503: there is no fallback to
 * BYTEA. Rows abandoned by a crash are reclaimed by a bounded, age-gated cleanup that never touches READY rows.
 */
@Slf4j
@Service
public class EventImageService {

    public static final class StorageUnavailableException extends RuntimeException {
        public StorageUnavailableException(Throwable cause) {
            super("image storage unavailable", cause);
        }
    }

    public record Uploaded(UUID imageId) {
    }

    public record Content(byte[] bytes, String contentType) {
    }

    private final EventImageMetadataPort metadata;
    private final ObjectStoragePort storage;
    private final StorageProperties props;
    private final ImageNormalizer normalizer;
    private final com.ticketing.shared.application.port.AuditPort audit;

    public EventImageService(EventImageMetadataPort metadata, ObjectStoragePort storage, StorageProperties props,
                             com.ticketing.shared.application.port.AuditPort audit) {
        this.audit = audit;
        this.metadata = metadata;
        this.storage = storage;
        this.props = props;
        this.normalizer = new ImageNormalizer(props.getImage());
    }

    public Uploaded upload(byte[] data, String originalFilename, String uploadedBy) {
        var images = normalizer.normalize(data); // InvalidImageException -> 400, nothing written anywhere
        UUID id = UUID.randomUUID();
        String bucket = props.getBuckets().getPublicMedia();
        String bannerKey = "events/" + id + "/banner.jpg";
        String thumbKey = "events/" + id + "/thumbnail.jpg";
        String bannerSha = sha256(images.banner().bytes());
        String thumbSha = sha256(images.thumbnail().bytes());
        metadata.insertPending(id, bucket, bannerKey, thumbKey, safeFilename(originalFilename), uploadedBy);
        try {
            storage.put(bucket, bannerKey, images.banner().bytes(), "image/jpeg", bannerSha);
            storage.put(bucket, thumbKey, images.thumbnail().bytes(), "image/jpeg", thumbSha);
            metadata.markReady(id, images.banner().bytes().length, bannerSha, images.thumbnail().bytes().length, thumbSha);
            auditUpload(id);
            return new Uploaded(id);
        } catch (RuntimeException failure) {
            compensate(id, bucket, bannerKey, thumbKey);
            if (failure instanceof ObjectStorageUnavailableException || failure instanceof com.ticketing.shared.storage.ObjectStorageException) {
                throw new StorageUnavailableException(failure);
            }
            throw failure;
        }
    }

    /**
     * AE-CAT-005 (SUPPLEMENTARY). Upload is object-storage + metadata work with no single database transaction, so the event is written in its
     * own short transaction after the image became READY; a failure here is counted and logged and never undoes a stored image. Neither the
     * original file name nor any content is copied.
     */
    private void auditUpload(UUID id) {
        try {
            audit.recordDurably(com.ticketing.shared.domain.AuditFact.success("EVENT_IMAGE_UPLOADED", audit.currentActor(), "EVENT_IMAGE", id)
                    .after("status", "READY").metadata("image_id", id).build());
        } catch (RuntimeException e) {
            log.error("Could not record the image upload audit event for {}: {}", id, e.getClass().getSimpleName());
        }
    }

    /** Best-effort and bounded: failures are left for the age-gated cleanup, which re-attempts the same deletes. */
    private void compensate(UUID id, String bucket, String bannerKey, String thumbKey) {
        try {
            metadata.markFailed(id);
        } catch (RuntimeException e) {
            log.warn("Could not mark image {} FAILED; cleanup will reclaim it", id);
        }
        deleteQuietly(bucket, bannerKey);
        deleteQuietly(bucket, thumbKey);
    }

    private void deleteQuietly(String bucket, String key) {
        try {
            storage.delete(bucket, key);
        } catch (RuntimeException e) {
            log.warn("Could not delete object {}/{} during compensation; cleanup will retry", bucket, key);
        }
    }

    /** @return empty when the image does not exist or is not READY/LEGACY. */
    public Optional<Content> read(UUID imageId, boolean thumbnail) {
        Optional<EventImageMetadataPort.Record> row = metadata.find(imageId);
        if (row.isEmpty()) return Optional.empty();
        var r = row.get();
        switch (r.status()) {
            case "LEGACY":
                return metadata.findLegacyContent(imageId).map(bytes -> new Content(bytes, r.contentType()));
            case "READY":
                try {
                    var object = storage.get(r.bucket(), thumbnail ? r.thumbnailObjectKey() : r.objectKey());
                    return Optional.of(new Content(object.content(), "image/jpeg"));
                } catch (ObjectNotFoundException missing) {
                    log.error("Image {} is READY in PostgreSQL but its object is missing from storage", imageId);
                    return Optional.empty();
                } catch (ObjectStorageUnavailableException outage) {
                    throw new StorageUnavailableException(outage);
                }
            default:
                return Optional.empty();
        }
    }

    /** Reclaims uploads that never finished. Bounded batch, age-gated, only PENDING/FAILED rows and only their own keys. */
    @Scheduled(fixedDelayString = "${ticketing.storage.cleanup.interval-ms:600000}", initialDelayString = "${ticketing.storage.cleanup.interval-ms:600000}")
    public int cleanupAbandonedUploads() {
        var cleanup = props.getCleanup();
        if (!cleanup.isEnabled()) return 0;
        return cleanupAbandonedUploads(Duration.ofMinutes(cleanup.getAbandonedAfterMinutes()), cleanup.getBatchLimit());
    }

    public int cleanupAbandonedUploads(Duration olderThan, int limit) {
        int reclaimed = 0;
        for (var row : metadata.findUnfinishedOlderThan(Instant.now().minus(olderThan), limit)) {
            try {
                storage.delete(row.bucket(), row.objectKey());
                if (row.thumbnailObjectKey() != null) storage.delete(row.bucket(), row.thumbnailObjectKey());
                if (metadata.deleteIfUnfinished(row.imageId())) reclaimed++;
            } catch (RuntimeException e) {
                log.warn("Abandoned image {} not reclaimed this round (storage unavailable)", row.imageId());
            }
        }
        return reclaimed;
    }

    /** The original name is informational only (never part of an object key): strip paths and control characters, cap the length. */
    static String safeFilename(String name) {
        if (name == null) return null;
        String base = name.replace('\\', '/');
        base = base.substring(base.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").trim();
        if (base.isEmpty()) return null;
        return base.length() > 255 ? base.substring(0, 255) : base;
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
