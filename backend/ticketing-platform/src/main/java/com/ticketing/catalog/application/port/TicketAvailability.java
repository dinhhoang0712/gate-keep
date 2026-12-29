package com.ticketing.catalog.application.port;

import java.time.Instant;

/**
 * Server-derived, ADVISORY description of what a ticket can currently do. Every mutation re-validates under locks;
 * this exists so clients never have to infer rules or parse error text. {@code unavailableReasonCode} is the single
 * most relevant stable reason when the ticket is not fully usable (null when it is).
 */
public record TicketAvailability(
        boolean canDisplayQr,
        boolean canTransfer,
        boolean canResend,
        boolean canVoid,
        String unavailableReasonCode,
        Instant transferDeadline,
        int remainingTransfers,
        boolean financialProtection,
        boolean nonFinancial) {

    public static final String NOT_ISSUED = "NOT_ISSUED";
    public static final String TRANSFERRED = "TRANSFERRED";
    public static final String CANCELLED = "CANCELLED";
    public static final String VOIDED = "VOIDED";
    public static final String REFUNDED = "REFUNDED";
    public static final String EVENT_CANCELLED = "EVENT_CANCELLED";
    public static final String REFUND_IN_PROGRESS = "REFUND_IN_PROGRESS";
    public static final String ALREADY_USED = "ALREADY_USED";
    public static final String USAGE_UNCERTAIN = "USAGE_UNCERTAIN";
    public static final String TRANSFER_CLOSED = "TRANSFER_CLOSED";
    public static final String TRANSFER_LIMIT = "TRANSFER_LIMIT";
    public static final String TRANSFERS_DISABLED = "TRANSFERS_DISABLED";
}
