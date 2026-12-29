package com.ticketing.catalog.infrastructure.persistence;

import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.EventCategory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class EventRepositoryAdapter implements EventRepositoryPort {

    private final SpringDataEventJpaRepository jpaRepository;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    @Override
    public Event save(Event event) {
        return toDomain(jpaRepository.save(toEntity(event)));
    }

    @Override
    public Optional<Event> findByEventId(UUID eventId) {
        return jpaRepository.findByEventId(eventId).map(EventRepositoryAdapter::toDomain);
    }

    @Override
    public List<Event> findAllByEventIds(java.util.Collection<UUID> eventIds) {
        if (eventIds == null || eventIds.isEmpty()) {
            return List.of();
        }
        return jpaRepository.findByEventIdIn(eventIds).stream().map(EventRepositoryAdapter::toDomain).toList();
    }

    @Override
    public List<Event> findAll() {
        return jpaRepository.findAll().stream().map(EventRepositoryAdapter::toDomain).toList();
    }

    /**
     * Per-event ADMISSION GATE, taken before the Event row lock (candidate hierarchy: L0 waitlist -> A account (BATCH-04) ->
     * G event gate -> L1 event -> L2 reservation -> L5 payment -> L3 ticket type -> L4 coupon).
     * <p>
     * Why: PostgreSQL row locks let a new {@code FOR SHARE} request join the existing shared holders instead of queueing
     * behind a waiting {@code FOR NO KEY UPDATE}, so sustained reservation traffic could starve an event cancel
     * (reproduced, see docs/design/batch-03/04 section 6). The gate is a transaction-scoped advisory lock on
     * (namespace, hash(eventId)): lifecycle mutators take it exclusively, reservation-side transactions take it shared, so
     * buyers still run in parallel with each other but a waiting mutator blocks LATER buyers of the same event (the
     * PostgreSQL lock manager does not let a new shared request overtake a queued conflicting one). Other events are
     * unaffected; a hash collision only serialises two events needlessly, never breaks correctness. Released automatically
     * at commit/rollback. No FIFO guarantee is claimed.
     * <p>
     * {@code ticketing.catalog.event-admission-gate}: {@code shared} (default), {@code exclusive} (every participant
     * exclusive - measured alternative) or {@code off} (row locks only - the pre-gate behaviour, a rollback switch).
     */
    private static final int GATE_NAMESPACE = 0x0B03_0001;

    @org.springframework.beans.factory.annotation.Value("${ticketing.catalog.event-admission-gate:shared}")
    private String gateMode = "shared";

    private void acquireGate(UUID eventId, boolean lifecycleMutator) {
        String mode = gateMode == null ? "shared" : gateMode.trim().toLowerCase(java.util.Locale.ROOT);
        if (mode.equals("off")) {
            return;
        }
        boolean exclusive = lifecycleMutator || mode.equals("exclusive");
        long msb = eventId.getMostSignificantBits();
        long lsb = eventId.getLeastSignificantBits();
        int key = (int) (msb ^ (msb >>> 32) ^ lsb ^ (lsb >>> 32));
        String function = exclusive ? "pg_advisory_xact_lock" : "pg_advisory_xact_lock_shared";
        entityManager.createNativeQuery("SELECT 1 FROM (SELECT " + function + "(?1, ?2)) AS gate")
                .setParameter(1, GATE_NAMESPACE).setParameter(2, key).getSingleResult();
    }

    @Override
    public Optional<Event> lockForLifecycle(UUID eventId) {
        acquireGate(eventId, true);
        return jpaRepository.lockForLifecycle(eventId).flatMap(this::loadFresh);
    }

    @Override
    public Optional<Event> lockShared(UUID eventId) {
        acquireGate(eventId, false);
        return jpaRepository.lockShared(eventId).flatMap(this::loadFresh);
    }

    /**
     * Called only after the row lock is held. With open-in-view the request's persistence context may already
     * contain an older copy of this event (e.g. from the management-access check), so it is refreshed: the
     * lifecycle guards must see the committed state that the lock protects.
     */
    private Optional<Event> loadFresh(UUID eventId) {
        return jpaRepository.findByEventId(eventId).map(entity -> {
            entityManager.refresh(entity);
            return toDomain(entity);
        });
    }

    @Override
    public List<Event> searchPublic(String query, EventCategory category, Instant now, int limit) {
        return jpaRepository.findAll(publicSpec(query, category, now),
                        PageRequest.of(0, limit, Sort.by(Sort.Order.asc("startsAt"), Sort.Order.asc("id"))))
                .stream().map(EventRepositoryAdapter::toDomain).toList();
    }

    @Override
    public EventPage searchPublicPage(String query, EventCategory category, Instant now, int page, int size) {
        var result = jpaRepository.findAll(publicSpec(query, category, now),
                PageRequest.of(page, size, Sort.by(Sort.Order.asc("startsAt"), Sort.Order.asc("id"))));
        return new EventPage(result.stream().map(EventRepositoryAdapter::toDomain).toList(), result.getTotalElements());
    }

    @Override
    public EventPage searchManagePage(String ownerEmail, String query, EventStatus status, EventCategory category, ManageSort sort, int page, int size) {
        Specification<EventEntity> spec = Specification.where(textSpec(query));
        if (ownerEmail != null) {
            String owner = ownerEmail.trim().toLowerCase(Locale.ROOT);
            spec = spec.and((root, q, cb) -> cb.equal(cb.lower(root.get("organizerId")), owner));
        }
        if (status != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), status.name()));
        }
        if (category != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("category"), category.name()));
        }
        Sort order = switch (sort == null ? ManageSort.NEWEST : sort) {
            case NEWEST -> Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
            case START_DESC -> Sort.by(Sort.Order.desc("startsAt"), Sort.Order.desc("id"));
            case START_ASC -> Sort.by(Sort.Order.asc("startsAt"), Sort.Order.asc("id"));
        };
        var result = jpaRepository.findAll(spec, PageRequest.of(page, size, order));
        return new EventPage(result.stream().map(EventRepositoryAdapter::toDomain).toList(), result.getTotalElements());
    }

    @Override
    public List<Event> findByOrganizer(String organizerId) {
        return jpaRepository.findByOwnerOrdered(organizerId.trim().toLowerCase(Locale.ROOT)).stream().map(EventRepositoryAdapter::toDomain).toList();
    }

    @Override
    @SuppressWarnings("unchecked")
    public java.util.Map<UUID, Long> findMinAvailablePriceCents(java.util.Collection<UUID> eventIds) {
        if (eventIds == null || eventIds.isEmpty()) {
            return java.util.Map.of();
        }
        List<Object[]> rows = entityManager.createNativeQuery(
                        "SELECT event_id, MIN(price_cents) FROM ticket_types "
                                + "WHERE event_id IN (:ids) AND issued_count + reserved_count < quota GROUP BY event_id")
                .setParameter("ids", eventIds).getResultList();
        java.util.Map<UUID, Long> out = new java.util.HashMap<>();
        for (Object[] r : rows) {
            out.put((UUID) r[0], ((Number) r[1]).longValue());
        }
        return out;
    }

    /** One predicate shared by the data query and the count query (Spring Data runs both from the same Specification). */
    private static Specification<EventEntity> publicSpec(String query, EventCategory category, Instant now) {
        Specification<EventEntity> spec = Specification.<EventEntity>where((root, q, cb) -> cb.equal(root.get("status"), EventStatus.PUBLISHED.name()))
                .and((root, q, cb) -> cb.greaterThan(root.get("endsAt"), now))
                .and(textSpec(query));
        if (category != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("category"), category.name()));
        }
        return spec;
    }

    private static Specification<EventEntity> textSpec(String query) {
        if (query == null || query.isBlank()) {
            return (root, q, cb) -> cb.conjunction();
        }
        String like = "%" + query.trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return (root, q, cb) -> cb.or(
                cb.like(cb.lower(root.get("name")), like, '\\'),
                cb.like(cb.lower(cb.coalesce(root.<String>get("venue"), "")), like, '\\'));
    }

    private static EventEntity toEntity(Event event) {
        return EventEntity.builder()
                .id(event.getId())
                .eventId(event.getEventId())
                .name(event.getName())
                .venue(event.getVenue())
                .startsAt(event.getStartsAt())
                .endsAt(event.getEndsAt())
                .status(event.getStatus().name())
                .createdAt(event.getCreatedAt())
                .organizerId(event.getOrganizerId())
                .description(event.getDescription())
                .bannerUrl(event.getBannerUrl())
                .category(event.getCategory() == null ? null : event.getCategory().name())
                .salesStartAt(event.getSalesStartAt()).salesEndAt(event.getSalesEndAt())
                .cancelledAt(event.getCancelledAt()).cancelReason(event.getCancelReason()).cancelledBy(event.getCancelledBy())
                .build();
    }

    private static Event toDomain(EventEntity entity) {
        return Event.builder()
                .id(entity.getId())
                .eventId(entity.getEventId())
                .name(entity.getName())
                .venue(entity.getVenue())
                .startsAt(entity.getStartsAt())
                .endsAt(entity.getEndsAt())
                .status(EventStatus.valueOf(entity.getStatus()))
                .createdAt(entity.getCreatedAt())
                .organizerId(entity.getOrganizerId())
                .description(entity.getDescription())
                .bannerUrl(entity.getBannerUrl())
                .category(entity.getCategory() == null ? null : EventCategory.valueOf(entity.getCategory()))
                .salesStartAt(entity.getSalesStartAt()).salesEndAt(entity.getSalesEndAt())
                .cancelledAt(entity.getCancelledAt()).cancelReason(entity.getCancelReason()).cancelledBy(entity.getCancelledBy())
                .build();
    }
}
