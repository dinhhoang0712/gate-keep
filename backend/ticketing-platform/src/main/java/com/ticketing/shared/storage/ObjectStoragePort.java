package com.ticketing.shared.storage;

import java.util.Optional;

/**
 * Provider-independent object storage. Business code depends only on this port; the S3 SDK lives in
 * {@code shared.storage.s3}. Objects are immutable once written under their key (callers use unique keys), so every
 * operation is idempotent and safe to retry. Content is held in memory: callers must bound sizes (event images are
 * limited to a few hundred KiB after normalisation).
 */
public interface ObjectStoragePort {

    /** Stores the bytes and verifies the result (SHA-256 sent to the server, length confirmed by HEAD). Idempotent for the same key. */
    void put(String bucket, String key, byte[] content, String contentType, String sha256Hex);

    /** @throws ObjectNotFoundException when the object does not exist; {@link ObjectStorageUnavailableException} on outage. */
    StoredObject get(String bucket, String key);

    Optional<ObjectInfo> head(String bucket, String key);

    /** Deleting a missing object is not an error. */
    void delete(String bucket, String key);

    record StoredObject(byte[] content, String contentType) {
    }

    record ObjectInfo(long contentLength, String contentType) {
    }
}
