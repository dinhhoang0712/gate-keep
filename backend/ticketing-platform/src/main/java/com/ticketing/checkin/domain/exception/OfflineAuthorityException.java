package com.ticketing.checkin.domain.exception;

/** A refused offline-authority operation. {@code code} is stable and safe to expose; the message never carries keys or payloads. */
public class OfflineAuthorityException extends RuntimeException {
    public static final String GATE_DISABLED = "OFFLINE_GATE_DISABLED";
    public static final String AUTHORITY_EXISTS = "OFFLINE_AUTHORITY_EXISTS";
    public static final String EVENT_NOT_ELIGIBLE = "OFFLINE_EVENT_NOT_ELIGIBLE";
    public static final String DEVICE_NOT_ELIGIBLE = "OFFLINE_DEVICE_NOT_ELIGIBLE";
    public static final String NOT_FOUND = "OFFLINE_DESIGNATION_NOT_FOUND";
    public static final String FORBIDDEN_TRANSITION = "OFFLINE_FORBIDDEN_TRANSITION";
    public static final String EVIDENCE_REQUIRED = "OFFLINE_EVIDENCE_REQUIRED";
    public static final String INVALID_REQUEST = "OFFLINE_INVALID_REQUEST";

    private final String code;

    public OfflineAuthorityException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
