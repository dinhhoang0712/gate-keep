package com.ticketing.catalog.application.port;

/** What a cancellation attempt actually did - never an ambiguous silent no-op. */
public enum CancelOutcome {
    /** Held tickets were released (RESERVED -> CANCELLED, quota and coupon redemption given back). */
    CANCELLED,
    /** No ticket of the reservation was RESERVED any more (already released, issued, or unknown). */
    NOTHING_TO_RELEASE,
    /** A PENDING/COMPLETED payment protects the hold; nothing changed. */
    PROTECTED
}
