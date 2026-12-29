package com.ticketing.payment.application.port;

import java.time.Instant;
import java.util.UUID;

/** Payment's view of "what does this reservation cost" - implemented by an adapter over catalog,
 * so the amount is always the server's, never the client's. */
public interface ReservationPricingPort {

    record Quote(long amountCents, Instant expiresAt) {
    }

    /** @throws RuntimeException (catalog's ReservationNotFound/NotPayable) if it cannot be paid. */
    Quote quote(UUID reservationId, String requesterEmail);

    /** Fails (as not-found) unless the reservation belongs to {@code requesterEmail}. */
    void assertOwnedBy(UUID reservationId, String requesterEmail);

    /** Whether the reservation's tickets are still held (no ownership check; internal use). */
    boolean isStillHeld(UUID reservationId);

    void lockReservation(UUID reservationId);

    /** Event (FOR SHARE) then reservation; only for initiating a payment. */
    void lockReservationForNewPayment(UUID reservationId);

    /** Event admission gate (shared) + event FOR SHARE, then reservation; the entry of a refund claim (BATCH-08 D-B08-18). */
    void lockReservationForUsageDecision(UUID reservationId);

    /** Event timing/status and ticket states for refund eligibility; call after {@link #lockReservation}. */
    com.ticketing.catalog.application.port.RefundFacts refundFacts(UUID reservationId);
}
