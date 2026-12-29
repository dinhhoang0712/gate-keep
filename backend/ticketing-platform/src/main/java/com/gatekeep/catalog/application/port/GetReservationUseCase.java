package com.gatekeep.catalog.application.port;

import java.util.UUID;

public interface GetReservationUseCase {
    /** Owner only: a missing reservation and somebody else's look identical (ReservationNotFoundException). ADMIN has no bypass. */
    ReservationView getReservation(UUID reservationId, String requesterEmail);
}
