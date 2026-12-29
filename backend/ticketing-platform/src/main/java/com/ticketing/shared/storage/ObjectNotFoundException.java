package com.ticketing.shared.storage;

public class ObjectNotFoundException extends ObjectStorageException {
    public ObjectNotFoundException(String bucket, String key) {
        super("Object not found: " + bucket + "/" + key);
    }
}
