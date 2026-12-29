package com.ticketing.catalog.application.port;

import java.util.UUID;

public interface BuyerCancelReservationUseCase {
    /**
     * Owner-initiated release of an unpaid hold. Returns normally when the hold was released now, or was already
     * released without ever being fulfilled (idempotent retry, e.g. after the system expired it).
     *
     * @throws com.ticketing.catalog.domain.exception.ReservationNotFoundException not the caller's (or missing)
     * @throws com.ticketing.catalog.domain.exception.ReservationNotCancellableException protected by a payment, or fulfilled
     */
    void cancel(UUID reservationId, String requesterEmail);
}
