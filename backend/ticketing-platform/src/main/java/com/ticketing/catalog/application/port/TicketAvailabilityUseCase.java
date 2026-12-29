package com.ticketing.catalog.application.port;

import com.ticketing.catalog.domain.model.Ticket;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface TicketAvailabilityUseCase {
    /** One availability per ticket id (read-only, no locks). */
    Map<UUID, TicketAvailability> availabilityOf(List<Ticket> tickets);

    default TicketAvailability availabilityOf(Ticket ticket) {
        return availabilityOf(List.of(ticket)).get(ticket.getTicketId());
    }
}
