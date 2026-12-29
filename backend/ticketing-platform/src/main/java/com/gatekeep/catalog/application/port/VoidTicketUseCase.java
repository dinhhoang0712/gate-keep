package com.gatekeep.catalog.application.port;

import com.gatekeep.catalog.domain.model.Ticket;

public interface VoidTicketUseCase {
    Ticket voidTicket(VoidTicketCommand command);
}
