package com.ticketing.catalog.web.dto;

import com.ticketing.catalog.domain.model.EventCategory;
import com.ticketing.catalog.domain.model.EventStatus;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/** Length limits are enforced in Unicode code points by the service (400). */
public record CreateEventRequest(
        @NotBlank String name,
        String venue,
        @NotNull @Future Instant startsAt,
        @NotNull Instant endsAt,
        String description,
        String bannerUrl,
        /** DRAFT (hidden until published) or PUBLISHED; omitted = PUBLISHED. */
        EventStatus status,
        EventCategory category,
        Instant salesStartAt,
        Instant salesEndAt
) {
}
