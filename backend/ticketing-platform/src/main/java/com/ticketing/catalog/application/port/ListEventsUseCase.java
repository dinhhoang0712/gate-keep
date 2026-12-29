package com.ticketing.catalog.application.port;

import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventCategory;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.shared.domain.Actor;

import java.util.List;

public interface ListEventsUseCase {
    /** Every event, any status - internal use. */
    List<Event> listEvents();

    /** What the public may see: PUBLISHED and not yet ended, optionally filtered by name/venue (legacy, max 100). */
    List<Event> listPublicEvents(String query);

    /** Legacy list with an optional category filter. */
    List<Event> listPublicEvents(String query, EventCategory category);

    /** Paged public catalog: filter, then count and slice from the same predicate. */
    EventRepositoryPort.EventPage listPublicEventsPage(String query, EventCategory category, int page, int size);

    /** Lowest available ticket price per event id in one query; absent key = no available ticket type. Never widens visibility: ids come from the caller. */
    java.util.Map<java.util.UUID, Long> minPriceCents(java.util.Collection<java.util.UUID> eventIds);

    /** The events this actor manages: all for ADMIN, own for ORGANIZER. */
    List<Event> listManageableEvents(Actor actor);

    /** Paged management list; owner scope, status/category/search apply before pagination. */
    EventRepositoryPort.EventPage listManageableEventsPage(Actor actor, String query, EventStatus status, EventCategory category,
                                                           EventRepositoryPort.ManageSort sort, int page, int size);
}
