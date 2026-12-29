package com.ticketing.shared.storage;

/** The storage provider could not be reached, timed out or answered with a server error; the result of the call is uncertain. */
public class ObjectStorageUnavailableException extends ObjectStorageException {
    public ObjectStorageUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
