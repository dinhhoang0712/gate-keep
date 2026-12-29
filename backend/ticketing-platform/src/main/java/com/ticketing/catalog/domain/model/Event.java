package com.ticketing.catalog.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Event {
    private Long id;
    private UUID eventId;
    private String name;
    private String venue;
    private Instant startsAt;
    private Instant endsAt;
    private EventStatus status;
    private Instant createdAt;
    /** The account (JWT subject, lower-cased) that owns this event; null = pre-organizer data, ADMIN-only. */
    private String organizerId;
    private String description;
    private String bannerUrl;
    private EventCategory category;
    private Instant salesStartAt;
    private Instant salesEndAt;
    /** Set once when the event is cancelled; never overwritten (idempotent cancel keeps the original). */
    private Instant cancelledAt;
    private String cancelReason;
    /** Audit only - never exposed in API responses. */
    private String cancelledBy;

    /** The event has not ended yet: a PUBLISHED event whose end is reached is effectively over (no COMPLETED job needed). */
    public boolean isTimeEligible(Instant now) {
        return endsAt.isAfter(now);
    }

    public boolean isOpenForSales(Instant now) {
        return status == EventStatus.PUBLISHED && endsAt.isAfter(now)
                && (salesStartAt == null || !now.isBefore(salesStartAt))
                && (salesEndAt == null || now.isBefore(salesEndAt));
    }
}
