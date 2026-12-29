package com.ticketing.catalog.web.dto;

import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventCategory;

import java.time.Instant;
import java.util.UUID;

/** The organizer's identity and the cancelling actor (emails) are deliberately not exposed on this shape. */
public record EventResponse(
        UUID eventId,
        String name,
        String venue,
        Instant startsAt,
        Instant endsAt,
        String status,
        String description,
        String bannerUrl,
        EventCategory category,
        Instant salesStartAt,
        Instant salesEndAt,
        Instant createdAt,
        Instant cancelledAt,
        String cancelReason,
        Long minPriceCents
) {
    public static EventResponse from(Event event) {
        return from(event, null);
    }

    /** {@code minPriceCents}: lowest price among ticket types with stock left; null when there is none. */
    public static EventResponse from(Event event, Long minPriceCents) {
        return new EventResponse(
                event.getEventId(), event.getName(), event.getVenue(), event.getStartsAt(), event.getEndsAt(),
                event.getStatus().name(), event.getDescription(), safeBanner(event.getBannerUrl()), event.getCategory(),
                event.getSalesStartAt(), event.getSalesEndAt(), event.getCreatedAt(),
                event.getCancelledAt(), event.getCancelReason(), minPriceCents);
    }

    /**
     * Legacy rows may hold a banner saved before URL validation existed (http:, javascript:, data: ...). The stored value is
     * never rewritten; the response simply does not expose anything a browser could render unsafely.
     */
    static String safeBanner(String url) {
        if (url == null) return null;
        String v = url.trim();
        boolean appPath = v.startsWith("/") && !v.startsWith("//");
        boolean https = v.regionMatches(true, 0, "https://", 0, 8);
        boolean localHttp = v.regionMatches(true, 0, "http://localhost", 0, 16) || v.startsWith("http://127.0.0.1");
        return appPath || https || localHttp ? url : null;
    }
}
