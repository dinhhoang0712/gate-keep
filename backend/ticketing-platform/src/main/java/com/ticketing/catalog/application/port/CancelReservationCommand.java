package com.ticketing.catalog.application.port;

import java.util.UUID;

/** {@code ignorePaymentGuard}: only for RB-1, releasing a FREE (no money captured) reservation of a cancelled event. */
public record CancelReservationCommand(UUID reservationId, String reason, boolean ignorePaymentGuard) {
    public CancelReservationCommand(UUID reservationId, String reason) {
        this(reservationId, reason, false);
    }
}
