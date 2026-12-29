package com.gatekeep.catalog.application.port;

import com.gatekeep.catalog.domain.model.TicketType;

public interface CreateTicketTypeUseCase {
    TicketType createTicketType(CreateTicketTypeCommand command);
}
