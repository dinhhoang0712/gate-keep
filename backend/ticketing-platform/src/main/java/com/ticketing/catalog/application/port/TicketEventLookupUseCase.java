package com.ticketing.catalog.application.port;

import com.ticketing.catalog.domain.model.Event;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Events behind a set of tickets the caller has ALREADY been authorised to see (own tickets / ADMIN detail). Resolves the whole
 * set in one query and returns events in every lifecycle state, unlike the public event endpoint (404 once ended or cancelled).
 * Not an authorisation point: never call it with ids that did not come from an authorised ticket read.
 */
public interface TicketEventLookupUseCase {
    Map<UUID, Event> eventsOf(Collection<UUID> eventIds);
}
