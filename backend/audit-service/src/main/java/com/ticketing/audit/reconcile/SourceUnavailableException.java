package com.ticketing.audit.reconcile;

/** The source could not give an authoritative answer (network, timeout, 5xx, rejected credential, malformed page). Never a statement about any event. */
public class SourceUnavailableException extends Exception {
    private final String reason;

    public SourceUnavailableException(String reason, Throwable cause) {
        super(reason, cause);
        this.reason = reason;
    }

    /** A short closed code, safe to persist (no URL, credential or payload). */
    public String reason() {
        return reason;
    }
}
