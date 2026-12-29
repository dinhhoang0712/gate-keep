package com.gatekeep.catalog.application.port;

import com.gatekeep.catalog.domain.model.Event;

import java.util.UUID;

public interface GetEventUseCase {
    Event getEvent(UUID eventId);
}
