package com.gatekeep.catalog.application.port;

import com.gatekeep.catalog.domain.model.Event;

public interface CreateEventUseCase {
    Event createEvent(CreateEventCommand command);
}
