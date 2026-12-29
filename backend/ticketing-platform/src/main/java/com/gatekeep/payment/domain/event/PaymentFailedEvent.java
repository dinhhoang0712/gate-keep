package com.gatekeep.payment.domain.event;

import com.gatekeep.shared.domain.event.OutboxEvent;

import java.util.UUID;

public record PaymentFailedEvent(UUID eventId, UUID paymentRequestId, UUID reservationId, String reason)
        implements OutboxEvent {
}
