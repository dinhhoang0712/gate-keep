package com.ticketing.catalog.web;

import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.GetEventUseCase;
import com.ticketing.catalog.application.port.ListEventsUseCase;
import com.ticketing.catalog.application.port.UpdateEventCommand;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.domain.exception.EventNotFoundException;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventCategory;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.domain.exception.InvalidEventInputException;
import com.ticketing.catalog.web.dto.PageResponse;
import com.ticketing.catalog.web.dto.CreateEventRequest;
import com.ticketing.catalog.web.dto.EventResponse;
import com.ticketing.catalog.web.dto.UpdateEventRequest;
import com.ticketing.shared.web.AuditRefusals;
import com.ticketing.shared.web.AuthenticatedUser;
import com.ticketing.shared.web.ManagementAccess;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class EventController {

    private final CreateEventUseCase createEventUseCase;
    private final GetEventUseCase getEventUseCase;
    private final ListEventsUseCase listEventsUseCase;
    private final UpdateEventUseCase updateEventUseCase;
    private final ManagementAccess access;
    private final java.time.Clock clock;
    private final AuditRefusals refusals;

    /** ADMIN or ORGANIZER. The creator becomes the event's organizer. */
    @PostMapping("/api/event")
    public ResponseEntity<EventResponse> createEvent(@Valid @RequestBody CreateEventRequest request,
                                                     @AuthenticationPrincipal Jwt jwt) {
        var event = createEventUseCase.createEvent(new CreateEventCommand(
                request.name(), request.venue(), request.startsAt(), request.endsAt(),
                AuthenticatedUser.email(jwt), request.description(), request.bannerUrl(), request.status(),
                request.category(), request.salesStartAt(), request.salesEndAt()));
        return ResponseEntity.status(HttpStatus.CREATED).body(EventResponse.from(event));
    }

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;

    /**
     * Public catalog: published, not yet ended, soonest first. Without {@code page}/{@code size} the legacy array
     * is returned; with either, a {@link PageResponse} (default size 20, clamped to 100).
     */
    @GetMapping("/api/event")
    public Object listEvents(@RequestParam(required = false) String q, @RequestParam(required = false) String category,
                             @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        EventCategory cat = parseCategory(category);
        if (page == null && size == null) {
            return withMinPrice(listEventsUseCase.listPublicEvents(q, cat));
        }
        int p = validPage(page);
        int s = validSize(size);
        var result = listEventsUseCase.listPublicEventsPage(q, cat, p, s);
        return PageResponse.of(withMinPrice(result.content()), p, s, result.totalElements());
    }

    /** ADMIN: every event; ORGANIZER: their own - any status (this is where drafts are visible). */
    @GetMapping("/api/manage/events")
    public Object listManageableEvents(@RequestParam(required = false) String q, @RequestParam(required = false) String category,
                                       @RequestParam(required = false) String status,
                                       @RequestParam(required = false) String sort,
                                       @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
                                       @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        var actor = access.actor(jwt, authentication);
        EventCategory cat = parseCategory(category);
        EventStatus st = parseStatus(status);
        var order = EventRepositoryPort.ManageSort.parse(sort);
        if (order == null) {
            throw new InvalidEventInputException("sort must be newest, start or start_asc");
        }
        if (page == null && size == null && q == null && cat == null && st == null && sort == null) {
            return listEventsUseCase.listManageableEvents(actor).stream().map(EventResponse::from).toList();
        }
        int p = validPage(page);
        int s = validSize(size);
        return toPage(listEventsUseCase.listManageableEventsPage(actor, q, st, cat, order, p, s), p, s);
    }

    /** One grouped query for the whole list (no per-event lookups). */
    private List<EventResponse> withMinPrice(List<Event> events) {
        var prices = listEventsUseCase.minPriceCents(events.stream().map(Event::getEventId).toList());
        return events.stream().map(e -> EventResponse.from(e, prices.get(e.getEventId()))).toList();
    }

    private static PageResponse<EventResponse> toPage(EventRepositoryPort.EventPage result, int page, int size) {
        return PageResponse.of(result.content().stream().map(EventResponse::from).toList(), page, size, result.totalElements());
    }

    private static int validPage(Integer page) {
        if (page == null) return 0;
        if (page < 0) throw new InvalidEventInputException("page must not be negative");
        return page;
    }

    private static int validSize(Integer size) {
        if (size == null) return DEFAULT_PAGE_SIZE;
        if (size < 1) throw new InvalidEventInputException("size must be at least 1");
        return Math.min(size, MAX_PAGE_SIZE);
    }

    private static EventCategory parseCategory(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return EventCategory.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidEventInputException("Unknown category");
        }
    }

    private static EventStatus parseStatus(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return EventStatus.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidEventInputException("Unknown status");
        }
    }

    /** Public while published and not yet ended (the list uses the same cut-off); otherwise 404 unless the caller manages it. */
    @GetMapping("/api/event/{eventId}")
    public EventResponse getEvent(@PathVariable UUID eventId, @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        Event event = getEventUseCase.getEvent(eventId);
        boolean publiclyVisible = event.getStatus() == EventStatus.PUBLISHED && event.getEndsAt().isAfter(clock.instant());
        if (!publiclyVisible && !access.canManageWithCurrentAuthority(eventId, jwt)) {
            throw new EventNotFoundException(eventId);
        }
        return EventResponse.from(event, listEventsUseCase.minPriceCents(List.of(eventId)).get(eventId));
    }

    @PatchMapping("/api/event/{eventId}")
    public EventResponse updateEvent(@PathVariable UUID eventId, @Valid @RequestBody UpdateEventRequest request,
                                     @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        String action = request.status() == EventStatus.CANCELLED ? "EVENT_CANCELLED" : request.status() == EventStatus.PUBLISHED ? "EVENT_PUBLISHED" : "EVENT_UPDATED";
        return refusals.around(action, "EVENT", eventId, eventId, () -> {
            access.assertCanManage(eventId, jwt, authentication);
            return EventResponse.from(updateEventUseCase.updateEvent(new UpdateEventCommand(
                    eventId, request.name(), request.venue(), request.description(), request.bannerUrl(),
                    request.startsAt(), request.endsAt(), request.status(), request.category(),
                    request.salesStartAt(), request.salesEndAt(), request.clearSalesSchedule(),
                    request.cancelReason(), AuthenticatedUser.email(jwt))));
        });
    }
}
