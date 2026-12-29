package com.ticketing.catalog.application.port;

import com.ticketing.catalog.domain.model.TicketStatus;

import java.util.UUID;

public record VoidTicketCommand(
        UUID ticketId,
        TicketStatus status,
        String reason,
        String actor
) {
    public VoidTicketCommand(UUID ticketId, TicketStatus status, String reason) {
        this(ticketId, status, reason, null);
    }
}
