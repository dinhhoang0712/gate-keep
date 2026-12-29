package com.ticketing.shared.application.port;

import java.util.UUID;

/**
 * Called by catalog inside the event-cancellation transaction (gate + event row already locked). Payment records, per captured payment
 * whose tickets for the event are still ISSUED, a durable financial case so the refund obligation cannot be forgotten. It reads and
 * inserts case rows only: it takes no reservation/payment/ticket locks, so it cannot invert the lock hierarchy. Idempotent.
 */
public interface EventCancellationObligationPort {
    /** @return number of newly opened cases */
    int openObligationsForCancelledEvent(UUID eventId);
}
