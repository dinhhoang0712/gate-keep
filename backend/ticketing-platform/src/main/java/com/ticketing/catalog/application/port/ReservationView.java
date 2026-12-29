package com.ticketing.catalog.application.port;

import java.time.Instant;
import java.util.UUID;

/**
 * Owner's view of one reservation, derived from persisted tickets and payment state only - nothing historical is
 * fabricated (gross price, discount and unit counts are not stored, so they are not reported). {@code canCancel} and
 * {@code canPay} are advisory: the commands re-check the real state and authorization.
 *
 * @param quantity units bought, or null when it cannot be derived reliably (ticket type missing or bundle size changed)
 */
public record ReservationView(UUID reservationId, UUID eventId, UUID ticketTypeId, String status, int physicalTicketCount,
                              Integer quantity, long totalCents, Instant expiresAt, Instant serverTime, String paymentStatus,
                              boolean canCancel, boolean canPay) {
}
