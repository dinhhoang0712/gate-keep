package com.gatekeep.catalog.application.port;

import com.gatekeep.catalog.domain.model.TicketStatus;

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
