package com.ticketing.notification.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Reads the ticket as it is NOW, at send time, so a QR is never mailed for a ticket that is no longer valid. */
public interface TicketEmailSourcePort {
    record TicketMailView(UUID ticketId, String ticketStatus, String qrPayload, String eventName, String venue,
                          Instant startsAt, String eventStatus) {
    }

    Optional<TicketMailView> find(UUID ticketId);
}
