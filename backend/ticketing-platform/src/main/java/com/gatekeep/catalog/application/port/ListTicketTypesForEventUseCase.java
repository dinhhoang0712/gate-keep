package com.gatekeep.catalog.application.port;

import com.gatekeep.catalog.domain.model.TicketType;

import java.util.List;
import java.util.UUID;

public interface ListTicketTypesForEventUseCase {
    List<TicketType> listTicketTypesForEvent(UUID eventId);
}
