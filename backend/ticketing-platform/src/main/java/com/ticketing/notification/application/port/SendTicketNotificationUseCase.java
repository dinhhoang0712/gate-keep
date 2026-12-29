package com.ticketing.notification.application.port;

import com.ticketing.notification.infrastructure.messaging.dto.TicketIssuedEvent;
import com.ticketing.notification.infrastructure.messaging.dto.TicketResendRequestedEvent;
import com.ticketing.notification.infrastructure.messaging.dto.TicketVoidedEvent;
import com.ticketing.notification.infrastructure.messaging.dto.WaitlistOfferedEvent;

/** Kafka-facing side of ticket notifications: validates the event and records a durable delivery. No SMTP here. */
public interface SendTicketNotificationUseCase {
    void handleTicketIssued(TicketIssuedEvent event);

    void handleTicketResend(TicketResendRequestedEvent event);

    void handleTicketVoided(TicketVoidedEvent event);

    /** A waiting buyer was given a time-limited hold on tickets. */
    void handleWaitlistOffered(WaitlistOfferedEvent event);
}
