package com.gatekeep.catalog.application.port;

public interface ReserveTicketUseCase {
    ReservationResult reserveTickets(ReserveTicketCommand command);
}
