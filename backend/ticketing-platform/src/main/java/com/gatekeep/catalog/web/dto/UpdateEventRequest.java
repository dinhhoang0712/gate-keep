package com.gatekeep.catalog.web.dto;

import com.gatekeep.catalog.domain.model.EventCategory;
import com.gatekeep.catalog.domain.model.EventStatus;

import java.time.Instant;

/** Every field optional - only what is sent changes. Length limits are enforced in code points by the service. */
public record UpdateEventRequest(
        String name,
        String venue,
        String description,
        String bannerUrl,
        Instant startsAt,
        Instant endsAt,
        EventStatus status,
        EventCategory category,
        Instant salesStartAt,
        Instant salesEndAt,
        boolean clearSalesSchedule,
        /** Required (1..500 characters) when status = CANCELLED. */
        String cancelReason
) {
}
