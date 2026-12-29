package com.ticketing.shared.application.port;

import java.util.UUID;

/**
 * Payment's answer to "is a refund claim active for this reservation?". A claim is written under the reservation anchor lock (L2),
 * so a caller that already holds L2 reads a value no concurrent refund claim can change before it commits (no check-then-act gap).
 * The check-in gate is protected separately: the claim voids the unused tickets through {@link TicketUsagePort} under the
 * per-ticket lock (L6), so a scan is either before the claim (the refund is refused) or after it (the scan is refused).
 */
public interface RefundClaimGuardPort {
    /** Active = claimed, being submitted, or submitted with an unconfirmed outcome. */
    boolean hasActiveRefundClaim(UUID reservationId);
}
