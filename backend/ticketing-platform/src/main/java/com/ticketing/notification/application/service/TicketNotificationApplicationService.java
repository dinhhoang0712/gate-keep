package com.ticketing.notification.application.service;

import com.ticketing.notification.application.port.NotificationDeliveryPort;
import com.ticketing.notification.application.port.SendTicketNotificationUseCase;
import com.ticketing.notification.domain.NotificationType;
import com.ticketing.notification.infrastructure.messaging.dto.TicketIssuedEvent;
import com.ticketing.notification.infrastructure.messaging.dto.TicketResendRequestedEvent;
import com.ticketing.notification.infrastructure.messaging.dto.TicketVoidedEvent;
import com.ticketing.notification.infrastructure.messaging.dto.WaitlistOfferedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.Map;

/**
 * Records a durable delivery for each ticket-related Kafka event and returns; the {@link NotificationDeliveryWorker} sends it.
 * A malformed event throws (Kafka retry then DLT) instead of being silently dropped. A duplicate event is a no-op (dedup_key).
 * The QR code is never copied into the delivery row: it is read from the ticket at send time.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class TicketNotificationApplicationService implements SendTicketNotificationUseCase {

    private final NotificationDeliveryPort deliveries;

    @Override
    public void handleTicketIssued(TicketIssuedEvent e) {
        if (e == null || e.eventId() == null || e.ticketId() == null || !StringUtils.hasText(e.holderEmail())) {
            throw new IllegalArgumentException("Ticket email requires an event ID, a ticket ID and a recipient");
        }
        boolean created = deliveries.enqueue("TICKET_ISSUED:" + e.eventId(), NotificationType.TICKET_ISSUED, e.holderEmail(),
                e.eventIdFk(), e.ticketId(), name(e.holderName()), null);
        log.info("Ticket-issued notification {} ticketId={}", created ? "queued" : "already queued", e.ticketId());
    }

    @Override
    public void handleTicketResend(TicketResendRequestedEvent e) {
        if (e == null || e.eventId() == null || e.ticketId() == null || !StringUtils.hasText(e.holderEmail())) {
            throw new IllegalArgumentException("Ticket resend requires an event ID, a ticket ID and a recipient");
        }
        boolean created = deliveries.enqueue("TICKET_RESEND:" + e.eventId(), NotificationType.TICKET_RESEND, e.holderEmail(),
                e.eventIdFk(), e.ticketId(), name(e.holderName()), null);
        log.info("Ticket-resend notification {} ticketId={}", created ? "queued" : "already queued", e.ticketId());
    }

    @Override
    public void handleTicketVoided(TicketVoidedEvent e) {
        if (e == null || e.eventId() == null || e.ticketId() == null) {
            throw new IllegalArgumentException("Cannot process ticket-voided notification: event or ticket ID is missing");
        }
        if (!StringUtils.hasText(e.holderEmail())) {
            log.info("Ticket {} {} - no holder email on the event, no notification", e.ticketId(), e.status());
            return;
        }
        Map<String, String> p = name(e.holderName());
        p.put("status", String.valueOf(e.status()));
        if (StringUtils.hasText(e.reason())) {
            p.put("reason", e.reason());
        }
        deliveries.enqueue("TICKET_VOIDED:" + e.eventId(), NotificationType.TICKET_VOIDED, e.holderEmail(), e.eventIdFk(), e.ticketId(), p, null);
    }

    @Override
    public void handleWaitlistOffered(WaitlistOfferedEvent e) {
        if (e == null || !StringUtils.hasText(e.holderEmail()) || e.reservationId() == null) {
            throw new IllegalArgumentException("Cannot process waitlist-offered notification: holderEmail or reservationId is missing");
        }
        Map<String, String> p = name(e.holderName());
        p.put("reservationId", e.reservationId().toString());
        p.put("ticketCount", String.valueOf(e.ticketCount()));
        p.put("eventName", e.eventName() == null ? "" : e.eventName());
        if (e.expiresAt() != null) {
            p.put("expiresAt", e.expiresAt().toString());
        }
        // At-least-once delivery (BATCH-09 contract): the offer's identity is entryId + reservationId.
        deliveries.enqueue("WAITLIST_OFFERED:" + e.entryId() + ":" + e.reservationId(), NotificationType.WAITLIST_OFFERED, e.holderEmail(), e.eventId(), null, p,
                e.expiresAt());
    }

    private static Map<String, String> name(String holderName) {
        Map<String, String> p = new HashMap<>();
        if (StringUtils.hasText(holderName)) {
            p.put("name", holderName);
        }
        return p;
    }
}
