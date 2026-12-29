package com.ticketing.catalog.application.port;

import com.ticketing.catalog.domain.model.TicketType;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TicketTypeRepositoryPort {
    TicketType save(TicketType ticketType);

    Optional<TicketType> findByTicketTypeId(UUID ticketTypeId);

    /** Row-locks the ticket type for the duration of the caller's transaction - see
     * IssueTicketApplicationService, which relies on this to make the quota check-then-increment
     * safe under concurrent purchases of the same ticket type. */
    Optional<TicketType> findByTicketTypeIdForUpdate(UUID ticketTypeId);

    List<TicketType> findByEventId(UUID eventId);

    /**
     * Scalar read (no managed entity is created, so nothing stale can linger in the persistence context) of what a
     * caller needs BEFORE taking locks: the owning event (lock order L1 before L3) and the bundle size.
     */
    Optional<TicketTypePreview> findPreviewByTicketTypeId(UUID ticketTypeId);

    record TicketTypePreview(UUID eventId, int bundleSize) {
    }
}
