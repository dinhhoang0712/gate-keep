package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.GetEventUseCase;
import com.ticketing.catalog.application.port.ListEventsUseCase;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.application.port.UpdateEventCommand;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.domain.exception.EventNotFoundException;
import com.ticketing.catalog.domain.exception.InvalidEventChangeException;
import com.ticketing.catalog.domain.exception.InvalidEventInputException;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventCategory;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.Actor;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Event lifecycle. Invalid input is {@link InvalidEventInputException} (HTTP 400); a rule of the current state
 * (cancelled, ended, dates locked by history, illegal transition) is {@link InvalidEventChangeException} (HTTP 409).
 * Every mutation takes the event lock first ({@code FOR NO KEY UPDATE}, see
 * {@link EventRepositoryPort#lockForLifecycle}) so lifecycle changes are serialised with reservation, guest
 * issuance, ticket-type creation and payment initiation, which take it {@code FOR SHARE}.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class EventApplicationService implements CreateEventUseCase, GetEventUseCase, ListEventsUseCase, UpdateEventUseCase {

    private static final int PUBLIC_LIST_LIMIT = 100;
    static final int MAX_NAME = 160;
    static final int MAX_VENUE = 200;
    static final int MAX_DESCRIPTION = 4000;
    static final int MAX_BANNER = 500;
    static final int MAX_REASON = 500;
    private static final Pattern RELATIVE_IMAGE = Pattern.compile("^/api/event-images/[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$");

    private final EventRepositoryPort eventRepositoryPort;
    private final TicketRepositoryPort ticketRepositoryPort;
    private final com.ticketing.shared.application.port.EventCancellationObligationPort cancellationObligations;
    private final com.ticketing.shared.application.port.EventCancellationNotificationPort cancellationNotifications;
    private final Clock clock;
    private final AuditPort audit;

    /** Development only: allow http://localhost banners. Default and production reject unapproved HTTP. */
    @Value("${ticketing.catalog.banner.allow-local-http:false}")
    private boolean allowLocalHttpBanner;

    @Override
    public Event createEvent(CreateEventCommand command) {
        EventStatus status = command.status() == null ? EventStatus.PUBLISHED : command.status();
        if (status != EventStatus.DRAFT && status != EventStatus.PUBLISHED) {
            throw new InvalidEventInputException("A new event can only start as DRAFT or PUBLISHED");
        }
        if (command.startsAt() == null || command.endsAt() == null) {
            throw new InvalidEventInputException("startsAt and endsAt are required");
        }
        Instant startsAt = micros(command.startsAt());
        Instant endsAt = micros(command.endsAt());
        if (!endsAt.isAfter(startsAt)) {
            throw new InvalidEventInputException("endsAt must be after startsAt");
        }
        String name = requireText(command.name(), "name", MAX_NAME);
        checkLength(command.venue(), "venue", MAX_VENUE);
        checkLength(command.description(), "description", MAX_DESCRIPTION);
        String banner = normalizeBanner(command.bannerUrl());
        Event event = Event.builder()
                .eventId(UUID.randomUUID())
                .name(name)
                .venue(command.venue())
                .startsAt(startsAt)
                .endsAt(endsAt)
                .status(status)
                .createdAt(clock.instant())
                .organizerId(command.organizerId() == null ? null : command.organizerId().trim().toLowerCase(Locale.ROOT))
                .description(command.description())
                .bannerUrl(banner)
                .category(command.category() == null ? EventCategory.OTHER : command.category())
                .salesStartAt(micros(command.salesStartAt()))
                .salesEndAt(micros(command.salesEndAt()))
                .build();
        validateSalesSchedule(event);
        Event saved = eventRepositoryPort.save(event);
        // AE-EVT-001: same transaction as the insert, last statement (no lock on shared rows).
        var actor = audit.currentActor();
        audit.record(AuditFact.success("EVENT_CREATED", actor, "EVENT", saved.getEventId()).scope(saved.getEventId())
                .after("title", saved.getName(), "status", saved.getStatus(), "category", saved.getCategory()).build());
        if (saved.getStatus() == EventStatus.PUBLISHED) { // created already public: that is a publication too
            audit.recordOnce(AuditIds.transition("EVENT", saved.getEventId(), "PUBLISHED"),
                    AuditFact.success("EVENT_PUBLISHED", actor, "EVENT", saved.getEventId()).scope(saved.getEventId()).after("status", EventStatus.PUBLISHED).build());
        }
        return saved;
    }

    @Override
    public Event updateEvent(UpdateEventCommand command) {
        // First access to this event in the transaction: the lock query must precede any other Event read.
        Event event = eventRepositoryPort.lockForLifecycle(command.eventId())
                .orElseThrow(() -> new EventNotFoundException(command.eventId()));
        Instant now = clock.instant();
        boolean cancelRequested = command.status() == EventStatus.CANCELLED;

        // ---- input validation (400) on the values that actually change (D-13) ----
        String reason = cancelRequested ? validReason(command.cancelReason()) : null;
        String name = event.getName();
        if (command.name() != null) {
            if (command.name().isBlank()) {
                throw new InvalidEventInputException("name must not be blank");
            }
            if (!command.name().equals(event.getName())) {
                name = requireText(command.name(), "name", MAX_NAME);
            }
        }
        String venue = event.getVenue();
        if (command.venue() != null && !command.venue().equals(event.getVenue())) {
            checkLength(command.venue(), "venue", MAX_VENUE);
            venue = command.venue();
        }
        String description = event.getDescription();
        if (command.description() != null && !command.description().equals(event.getDescription())) {
            checkLength(command.description(), "description", MAX_DESCRIPTION);
            description = command.description();
        }
        String banner = event.getBannerUrl();
        if (command.bannerUrl() != null && !command.bannerUrl().equals(event.getBannerUrl())) {
            banner = normalizeBanner(command.bannerUrl());
        }
        Instant startsAt = command.startsAt() == null ? event.getStartsAt() : micros(command.startsAt());
        Instant endsAt = command.endsAt() == null ? event.getEndsAt() : micros(command.endsAt());
        if (!endsAt.isAfter(startsAt)) {
            throw new InvalidEventInputException("endsAt must be after startsAt");
        }
        Instant salesStart = event.getSalesStartAt();
        Instant salesEnd = event.getSalesEndAt();
        if (command.clearSalesSchedule()) {
            if (command.salesStartAt() != null || command.salesEndAt() != null) {
                throw new InvalidEventInputException("Cannot clear and set the sales schedule together");
            }
            salesStart = null;
            salesEnd = null;
        } else {
            if ((command.salesStartAt() == null) != (command.salesEndAt() == null)) {
                throw new InvalidEventInputException("salesStartAt and salesEndAt must be sent together");
            }
            if (command.salesStartAt() != null) salesStart = micros(command.salesStartAt());
            if (command.salesEndAt() != null) salesEnd = micros(command.salesEndAt());
        }
        validateSalesWindow(salesStart, salesEnd, endsAt);

        // ---- lifecycle rules (409) ----
        if (event.getStatus() == EventStatus.CANCELLED) {
            if (cancelRequested && !changesAnything(command, event)) {
                return event; // idempotent retry: original cancellation metadata is preserved
            }
            throw new InvalidEventChangeException("Cannot edit a cancelled event");
        }
        if (event.getStatus() == EventStatus.COMPLETED) {
            throw new InvalidEventChangeException("Cannot edit a completed event");
        }
        if (!event.isTimeEligible(now)) {
            throw new InvalidEventChangeException("The event has already ended and can no longer be changed");
        }
        boolean datesChanged = !startsAt.equals(event.getStartsAt()) || !endsAt.equals(event.getEndsAt());
        if (datesChanged && ticketRepositoryPort.existsByEventId(event.getEventId())) {
            throw new InvalidEventChangeException("The event dates cannot change once tickets exist");
        }
        EventStatus target = command.status() == null || command.status() == event.getStatus()
                ? event.getStatus() : checkedTransition(event.getStatus(), command.status());

        EventStatus previousStatus = event.getStatus();
        String previousName = event.getName();
        List<String> changedFields = changedFields(event, name, venue, description, banner, startsAt, endsAt, salesStart, salesEnd, command.category());
        event.setName(name);
        event.setVenue(venue);
        event.setDescription(description);
        event.setBannerUrl(banner);
        event.setStartsAt(startsAt);
        event.setEndsAt(endsAt);
        event.setSalesStartAt(salesStart);
        event.setSalesEndAt(salesEnd);
        if (command.category() != null) {
            event.setCategory(command.category());
        }
        if (target == EventStatus.CANCELLED) {
            event.setCancelledAt(now);
            event.setCancelReason(reason);
            event.setCancelledBy(command.actorEmail() == null ? null : command.actorEmail().trim().toLowerCase(Locale.ROOT));
        }
        boolean newlyCancelled = target == EventStatus.CANCELLED && event.getStatus() != EventStatus.CANCELLED;
        event.setStatus(target);
        Event saved = eventRepositoryPort.save(event);
        if (newlyCancelled) {
            cancellationObligations.openObligationsForCancelledEvent(saved.getEventId());
            cancellationNotifications.enqueueForCancelledEvent(saved.getEventId(), saved.getName(), reason);
        }
        auditUpdate(saved, previousStatus, target, previousName, changedFields);
        return saved;
    }

    /** AE-EVT-002/003/004, recorded last in the transaction. Transitions use deterministic ids so a retry can never create a second record. */
    private void auditUpdate(Event saved, EventStatus previous, EventStatus target, String previousName, List<String> changedFields) {
        var actor = audit.currentActor();
        UUID id = saved.getEventId();
        if (!changedFields.isEmpty()) {
            var fact = AuditFact.success("EVENT_UPDATED", actor, "EVENT", id).scope(id)
                    .metadata("changed_fields", String.join(",", changedFields));
            if (changedFields.contains("title")) {
                fact.before("title", previousName).after("title", saved.getName());
            }
            audit.record(fact.build());
        }
        if (target != previous && target == EventStatus.PUBLISHED) {
            audit.recordOnce(AuditIds.transition("EVENT", id, "PUBLISHED"),
                    AuditFact.success("EVENT_PUBLISHED", actor, "EVENT", id).scope(id).before("status", previous).after("status", target).build());
        }
        if (target != previous && target == EventStatus.CANCELLED) {
            audit.recordOnce(AuditIds.transition("EVENT", id, "CANCELLED"),
                    AuditFact.success("EVENT_CANCELLED", actor, "EVENT", id).scope(id).before("status", previous).after("status", target).build());
        }
    }

    /** Names of the fields whose value actually changes; never their values (descriptions and venues can hold personal data). */
    private static List<String> changedFields(Event e, String name, String venue, String description, String banner, Instant startsAt,
                                              Instant endsAt, Instant salesStart, Instant salesEnd, EventCategory category) {
        List<String> changed = new java.util.ArrayList<>();
        if (!Objects.equals(name, e.getName())) changed.add("title");
        if (!Objects.equals(venue, e.getVenue())) changed.add("venue");
        if (!Objects.equals(description, e.getDescription())) changed.add("description");
        if (!Objects.equals(banner, e.getBannerUrl())) changed.add("banner");
        if (!Objects.equals(startsAt, e.getStartsAt())) changed.add("starts_at");
        if (!Objects.equals(endsAt, e.getEndsAt())) changed.add("ends_at");
        if (!Objects.equals(salesStart, e.getSalesStartAt()) || !Objects.equals(salesEnd, e.getSalesEndAt())) changed.add("sales_window");
        if (category != null && category != e.getCategory()) changed.add("category");
        return changed;
    }

    private static boolean changesAnything(UpdateEventCommand c, Event e) {
        return (c.name() != null && !c.name().equals(e.getName()))
                || (c.venue() != null && !c.venue().equals(e.getVenue()))
                || (c.description() != null && !c.description().equals(e.getDescription()))
                || (c.bannerUrl() != null && !c.bannerUrl().equals(e.getBannerUrl()))
                || (c.startsAt() != null && !micros(c.startsAt()).equals(e.getStartsAt()))
                || (c.endsAt() != null && !micros(c.endsAt()).equals(e.getEndsAt()))
                || (c.category() != null && c.category() != e.getCategory())
                || c.salesStartAt() != null || c.salesEndAt() != null || c.clearSalesSchedule();
    }

    private static String validReason(String reason) {
        String trimmed = reason == null ? "" : reason.trim();
        int points = trimmed.codePointCount(0, trimmed.length());
        if (points < 1 || points > MAX_REASON) {
            throw new InvalidEventInputException("A cancellation reason of 1 to " + MAX_REASON + " characters is required");
        }
        return trimmed;
    }

    private static String requireText(String value, String field, int max) {
        if (value == null || value.isBlank()) {
            throw new InvalidEventInputException(field + " must not be blank");
        }
        checkLength(value, field, max);
        return value;
    }

    private static void checkLength(String value, String field, int max) {
        if (value != null && value.codePointCount(0, value.length()) > max) {
            throw new InvalidEventInputException(field + " must be at most " + max + " characters");
        }
    }

    /** Blank clears the banner; otherwise HTTPS, the server's own relative image path, or explicitly allowed loopback HTTP. */
    String normalizeBanner(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        String value = url.trim();
        checkLength(value, "bannerUrl", MAX_BANNER);
        if (RELATIVE_IMAGE.matcher(value).matches()) {
            return value;
        }
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost();
            boolean hasHost = host != null && !host.isBlank() && uri.getRawUserInfo() == null;
            if ("https".equals(scheme) && hasHost) {
                return value;
            }
            if ("http".equals(scheme) && hasHost && allowLocalHttpBanner && isLoopback(host)) {
                return value;
            }
        } catch (java.net.URISyntaxException ignored) {
            // falls through to the rejection below
        }
        throw new InvalidEventInputException("bannerUrl must be an HTTPS URL or an uploaded image path");
    }

    private static boolean isLoopback(String host) {
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("localhost") || h.equals("127.0.0.1") || h.equals("[::1]") || h.equals("::1");
    }

    private static void validateSalesSchedule(Event event) {
        validateSalesWindow(event.getSalesStartAt(), event.getSalesEndAt(), event.getEndsAt());
    }

    private static void validateSalesWindow(Instant from, Instant until, Instant eventEnd) {
        if ((from == null) != (until == null) || (from != null && (!until.isAfter(from) || until.isAfter(eventEnd)))) {
            throw new InvalidEventInputException("Sales require both dates; closing must follow opening and be no later than event end");
        }
    }

    /** DRAFT -> PUBLISHED | CANCELLED, PUBLISHED -> CANCELLED. Nothing goes back to DRAFT once public
     * (buyers may already hold tickets) and CANCELLED/COMPLETED are final. */
    private static EventStatus checkedTransition(EventStatus from, EventStatus to) {
        boolean ok = (from == EventStatus.DRAFT && (to == EventStatus.PUBLISHED || to == EventStatus.CANCELLED))
                || (from == EventStatus.PUBLISHED && to == EventStatus.CANCELLED);
        if (!ok) {
            throw new InvalidEventChangeException("Cannot change an event from " + from + " to " + to);
        }
        return to;
    }

    static Instant micros(Instant value) {
        return value == null ? null : value.truncatedTo(ChronoUnit.MICROS);
    }

    @Override
    @Transactional(readOnly = true)
    public Event getEvent(UUID eventId) {
        return eventRepositoryPort.findByEventId(eventId)
                .orElseThrow(() -> new EventNotFoundException(eventId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Event> listEvents() {
        return eventRepositoryPort.findAll();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Event> listPublicEvents(String query) {
        return listPublicEvents(query, null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Event> listPublicEvents(String query, EventCategory category) {
        return eventRepositoryPort.searchPublic(query, category, clock.instant(), PUBLIC_LIST_LIMIT);
    }

    @Override
    @Transactional(readOnly = true)
    public EventRepositoryPort.EventPage listPublicEventsPage(String query, EventCategory category, int page, int size) {
        return eventRepositoryPort.searchPublicPage(query, category, clock.instant(), page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Map<UUID, Long> minPriceCents(java.util.Collection<UUID> eventIds) {
        return eventRepositoryPort.findMinAvailablePriceCents(eventIds);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Event> listManageableEvents(Actor actor) {
        return actor.admin() ? eventRepositoryPort.findAll() : eventRepositoryPort.findByOrganizer(actor.email());
    }

    @Override
    @Transactional(readOnly = true)
    public EventRepositoryPort.EventPage listManageableEventsPage(Actor actor, String query, EventStatus status,
                                                                  EventCategory category, EventRepositoryPort.ManageSort sort, int page, int size) {
        return eventRepositoryPort.searchManagePage(actor.admin() ? null : Objects.requireNonNullElse(actor.email(), ""), query, status, category, sort, page, size);
    }
}
