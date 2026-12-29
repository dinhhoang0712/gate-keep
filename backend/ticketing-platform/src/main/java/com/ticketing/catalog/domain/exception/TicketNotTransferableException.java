package com.ticketing.catalog.domain.exception;

/** A ticket operation (transfer, manual void, resend) refused by a business rule; {@code code} is the stable machine reason. */
public class TicketNotTransferableException extends RuntimeException {
    /** Stable reason codes (see docs/design/batch-06/13-API-Contract-Delta.md). */
    public static final String TRANSFER_NOT_ALLOWED = "TRANSFER_NOT_ALLOWED";
    public static final String TRANSFER_CLOSED = "TRANSFER_CLOSED";
    public static final String TRANSFER_LIMIT = "TRANSFER_LIMIT";
    public static final String EVENT_CANCELLED = "EVENT_CANCELLED";
    public static final String REFUND_IN_PROGRESS = "REFUND_IN_PROGRESS";
    public static final String ALREADY_USED = "ALREADY_USED";
    public static final String USAGE_UNCERTAIN = "USAGE_UNCERTAIN";
    public static final String NOT_ISSUED = "NOT_ISSUED";
    public static final String SELF_TRANSFER = "SELF_TRANSFER";
    public static final String TRANSFERS_DISABLED = "TRANSFERS_DISABLED";
    public static final String MANUAL_REFUNDED_NOT_ALLOWED = "MANUAL_REFUNDED_NOT_ALLOWED";

    private final String code;

    public TicketNotTransferableException(String message) {
        this(TRANSFER_NOT_ALLOWED, message);
    }

    public TicketNotTransferableException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
