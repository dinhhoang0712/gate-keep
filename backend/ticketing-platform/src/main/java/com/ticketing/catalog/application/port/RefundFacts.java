package com.ticketing.catalog.application.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What the payment module needs to know about a reservation to decide refund eligibility (no ownership check: internal use). */
public record RefundFacts(Instant eventStartsAt, boolean eventCancelled, List<TicketFact> tickets) {
    public record TicketFact(UUID ticketId, String status) {
    }
}
