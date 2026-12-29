package com.ticketing.catalog.application.port;

import java.util.UUID;

/** Sets a ticket type's quota to {@code quota}; {@code expectedQuota} is what the caller last saw (stale-screen guard). */
public record AdjustTicketTypeQuotaCommand(UUID eventId, UUID ticketTypeId, int quota, int expectedQuota, String reason) {
}
