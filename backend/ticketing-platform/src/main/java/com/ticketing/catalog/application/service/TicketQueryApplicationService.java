package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.GetTicketUseCase;
import com.ticketing.catalog.application.port.ListMyTicketsUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.ListTicketsForEventUseCase;
import com.ticketing.catalog.application.port.TicketEventLookupUseCase;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.domain.exception.TicketNotFoundException;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.Ticket;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TicketQueryApplicationService implements GetTicketUseCase, ListTicketsForEventUseCase, ListMyTicketsUseCase, TicketEventLookupUseCase {

    private final TicketRepositoryPort ticketRepositoryPort;
    private final EventRepositoryPort eventRepositoryPort;

    @Override
    public Ticket getTicket(UUID ticketId) {
        return ticketRepositoryPort.findByTicketId(ticketId)
                .orElseThrow(() -> new TicketNotFoundException(ticketId));
    }

    @Override
    public Ticket getTicketVisibleTo(UUID ticketId, String requesterEmail, boolean admin) {
        Ticket ticket = getTicket(ticketId);
        boolean owner = ticket.getOwnerEmail() != null && ticket.getOwnerEmail().equalsIgnoreCase(requesterEmail);
        if (!owner && !admin) {
            throw new TicketNotFoundException(ticketId);
        }
        return ticket;
    }

    @Override
    public Page<Ticket> listTicketsForEvent(UUID eventId, Pageable pageable) {
        return ticketRepositoryPort.findByEventId(eventId, pageable);
    }

    @Override
    public Page<Ticket> listMyTickets(String ownerEmail, Pageable pageable) {
        return ticketRepositoryPort.findByOwner(ownerEmail.trim().toLowerCase(), pageable);
    }

    @Override
    public Map<UUID, Event> eventsOf(Collection<UUID> eventIds) {
        var distinct = eventIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        return eventRepositoryPort.findAllByEventIds(distinct).stream().collect(Collectors.toMap(Event::getEventId, Function.identity(), (a, b) -> a));
    }
}
