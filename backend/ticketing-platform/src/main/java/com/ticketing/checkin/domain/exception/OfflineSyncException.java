package com.ticketing.checkin.domain.exception;

/** Batch-level refusal of a Sync v2 or lease request (sync-contract-v2-frozen.json). Nothing is stored when this is thrown. */
public class OfflineSyncException extends RuntimeException {
    public static final String DEVICE_NOT_FOUND = "DEVICE_NOT_FOUND";
    public static final String DEVICE_REVOKED = "DEVICE_REVOKED";
    public static final String AUTHORITY_NOT_ACTIVE = "AUTHORITY_NOT_ACTIVE";
    public static final String BATCH_CONFLICT = "BATCH_CONFLICT";
    public static final String BAD_REQUEST = "OFFLINE_BAD_REQUEST";
    public static final String BUNDLE_NOT_CONFIGURED = "OFFLINE_BUNDLE_NOT_CONFIGURED";

    private final String code;
    private final java.util.UUID deviceId;

    public OfflineSyncException(String code, String message) {
        this(code, message, null);
    }

    /** deviceId: the device the refusal is about, when it is known (it is recorded as the actor of the DENIED audit fact). */
    public OfflineSyncException(String code, String message, java.util.UUID deviceId) {
        super(message);
        this.code = code;
        this.deviceId = deviceId;
    }

    public java.util.UUID getDeviceId() {
        return deviceId;
    }

    public String getCode() {
        return code;
    }
}
