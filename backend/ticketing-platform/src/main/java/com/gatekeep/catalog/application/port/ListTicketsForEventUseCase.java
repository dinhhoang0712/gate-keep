package com.gatekeep.catalog.application.port;

import com.gatekeep.catalog.domain.model.Ticket;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface ListTicketsForEventUseCase {
    Page<Ticket> listTicketsForEvent(UUID eventId, Pageable pageable);
}
