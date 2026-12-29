package com.ticketing.identity.audit;

/** The audit fact could not be built or stored. For a mandatory SUCCESS event inside a business transaction this must roll the business change back. */
public class AuditRecordingException extends RuntimeException {
    public AuditRecordingException(String message, Throwable cause) {
        super(message, cause);
    }

    public AuditRecordingException(String message) {
        super(message);
    }
}
