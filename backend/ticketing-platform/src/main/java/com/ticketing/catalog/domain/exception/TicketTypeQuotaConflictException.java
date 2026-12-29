package com.ticketing.catalog.domain.exception;

/** A quota change that cannot be applied to the ticket type's current state (stale view, or below what is already sold or held). */
public class TicketTypeQuotaConflictException extends RuntimeException {
    public static final String QUOTA_CHANGED = "QUOTA_CHANGED";
    public static final String QUOTA_BELOW_COMMITTED = "QUOTA_BELOW_COMMITTED";

    private final String code;

    public TicketTypeQuotaConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
