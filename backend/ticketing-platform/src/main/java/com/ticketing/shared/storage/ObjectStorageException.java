package com.ticketing.shared.storage;

/** Base type of failures raised by {@link ObjectStoragePort}; never carries credentials or endpoints. */
public class ObjectStorageException extends RuntimeException {
    public ObjectStorageException(String message, Throwable cause) {
        super(message, cause);
    }

    public ObjectStorageException(String message) {
        super(message);
    }
}
