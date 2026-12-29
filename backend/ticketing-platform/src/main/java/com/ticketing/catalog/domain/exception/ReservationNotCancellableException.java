package com.ticketing.catalog.domain.exception;

import java.util.UUID;

/** The reservation exists and is yours, but can no longer be cancelled: a payment protects it, or it was already fulfilled. */
public class ReservationNotCancellableException extends RuntimeException {
    public ReservationNotCancellableException(UUID reservationId, String reason) {
        super("Reservation " + reservationId + " cannot be cancelled: " + reason);
    }
}
