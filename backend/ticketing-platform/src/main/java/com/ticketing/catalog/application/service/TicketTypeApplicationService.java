package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.AdjustTicketTypeQuotaCommand;
import com.ticketing.catalog.application.port.AdjustTicketTypeQuotaUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.ListTicketTypesForEventUseCase;
import com.ticketing.catalog.application.port.ReservationLockPort;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.domain.exception.EventNotFoundException;
import com.ticketing.catalog.domain.exception.InvalidEventChangeException;
import com.ticketing.catalog.domain.exception.InvalidEventInputException;
import com.ticketing.catalog.domain.exception.TicketTypeNotFoundException;
import com.ticketing.catalog.domain.exception.TicketTypeQuotaConflictException;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class TicketTypeApplicationService implements CreateTicketTypeUseCase, ListTicketTypesForEventUseCase, AdjustTicketTypeQuotaUseCase {

    static final int MAX_NAME = 120;
    static final int MAX_REASON = 250;
    /** Largest price whose x10 (cents -> internal scale) stays an exactly representable integer for the Web client. */
    static final long MAX_PRICE_CENTS = (9_007_199_254_740_991L) / 10;

    private final TicketTypeRepositoryPort ticketTypeRepositoryPort;
    private final EventRepositoryPort eventRepositoryPort;
    private final Clock clock;
    private final AuditPort audit;
    private final ReservationLockPort locks;

    @Override
    public TicketType createTicketType(CreateTicketTypeCommand command) {
        // Input first (400): nothing is clamped or rounded.
        String name = command.name();
        if (name == null || name.isBlank()) {
            throw new InvalidEventInputException("name must not be blank");
        }
        if (name.codePointCount(0, name.length()) > MAX_NAME) {
            throw new InvalidEventInputException("name must be at most " + MAX_NAME + " characters");
        }
        if (command.priceCents() < 0 || command.priceCents() > MAX_PRICE_CENTS) {
            throw new InvalidEventInputException("priceCents is out of the supported range");
        }
        if (command.quota() < 1) {
            throw new InvalidEventInputException("quota must be at least 1");
        }
        if (command.maxEntries() < 1 || command.maxEntries() > 50) {
            throw new InvalidEventInputException("maxEntries must be between 1 and 50");
        }
        if (command.bundleSize() < 1 || command.bundleSize() > 20 || command.bundleSize() > command.quota()) {
            throw new InvalidEventInputException("bundleSize must be between 1 and 20 and not exceed quota");
        }
        if (command.validFrom() == null || command.validUntil() == null
                || !command.validUntil().isAfter(command.validFrom())) {
            throw new InvalidEventInputException("validUntil must be after validFrom");
        }

        // L1 FOR SHARE: serialises with cancel/edit (FOR NO KEY UPDATE); queries fresh state.
        Event event = eventRepositoryPort.lockShared(command.eventId())
                .orElseThrow(() -> new EventNotFoundException(command.eventId()));
        if (event.getStatus() == EventStatus.CANCELLED || event.getStatus() == EventStatus.COMPLETED) {
            throw new InvalidEventChangeException("Ticket types cannot be added to a " + event.getStatus() + " event");
        }
        if (!event.isTimeEligible(clock.instant())) {
            throw new InvalidEventChangeException("The event has already ended");
        }

        TicketType ticketType = TicketType.builder()
                .ticketTypeId(UUID.randomUUID())
                .eventId(command.eventId())
                .name(name)
                .priceCents(command.priceCents())
                .quota(command.quota())
                .issuedCount(0)
                .validFrom(command.validFrom().truncatedTo(ChronoUnit.MICROS))
                .validUntil(command.validUntil().truncatedTo(ChronoUnit.MICROS))
                .createdAt(clock.instant())
                .maxEntries(command.maxEntries())
                .bundleSize(command.bundleSize())
                .build();
        TicketType saved = ticketTypeRepositoryPort.save(ticketType);
        // AE-CAT-001: same transaction, last statement; the event lock was taken first.
        audit.record(AuditFact.success("TICKET_TYPE_CREATED", audit.currentActor(), "TICKET_TYPE", saved.getTicketTypeId()).scope(saved.getEventId())
                .after("name", saved.getName(), "price_cents", saved.getPriceCents(), "quota", saved.getQuota(),
                        "max_entries", saved.getMaxEntries(), "bundle_size", saved.getBundleSize()).build());
        return saved;
    }

    /**
     * Changes a ticket type's quota (add slots, or trim what is still unsold). Lock order matches a reservation:
     * event gate (L1, FOR SHARE) then the ticket type row (L3, FOR UPDATE), so the change queues with concurrent
     * purchases and can never break {@code issued + reserved <= quota}. Freed room reaches the waitlist through the
     * normal promotion job; nothing here touches the waitlist.
     */
    @Override
    public TicketType adjustQuota(AdjustTicketTypeQuotaCommand command) {
        if (command.quota() < 1) {
            throw new InvalidEventInputException("quota must be at least 1");
        }
        String reason = command.reason() == null ? null : command.reason().trim();
        if (reason != null && reason.codePointCount(0, reason.length()) > MAX_REASON) {
            throw new InvalidEventInputException("reason must be at most " + MAX_REASON + " characters");
        }
        locks.applyLockTimeout(); // bound every lock wait (503 and a clean rollback, never a false business conflict)
        var preview = ticketTypeRepositoryPort.findPreviewByTicketTypeId(command.ticketTypeId())
                .filter(p -> p.eventId().equals(command.eventId()))
                .orElseThrow(() -> new TicketTypeNotFoundException(command.ticketTypeId()));
        Event event = eventRepositoryPort.lockShared(preview.eventId())
                .orElseThrow(() -> new EventNotFoundException(command.eventId()));
        if (event.getStatus() == EventStatus.CANCELLED || event.getStatus() == EventStatus.COMPLETED) {
            throw new InvalidEventChangeException("The quota of a " + event.getStatus() + " event cannot be changed");
        }
        if (!event.isTimeEligible(clock.instant())) {
            throw new InvalidEventChangeException("The event has already ended");
        }
        TicketType ticketType = ticketTypeRepositoryPort.findByTicketTypeIdForUpdate(command.ticketTypeId())
                .orElseThrow(() -> new TicketTypeNotFoundException(command.ticketTypeId()));
        int current = ticketType.getQuota();
        if (current != command.expectedQuota()) {
            throw new TicketTypeQuotaConflictException(TicketTypeQuotaConflictException.QUOTA_CHANGED,
                    "The quota is now " + current + ", not " + command.expectedQuota() + ". Reload and try again.");
        }
        long committed = (long) ticketType.getIssuedCount() + ticketType.getReservedCount();
        if (command.quota() < committed) {
            throw new TicketTypeQuotaConflictException(TicketTypeQuotaConflictException.QUOTA_BELOW_COMMITTED,
                    "The quota cannot be below " + committed + " (tickets already issued or held).");
        }
        if (ticketType.getBundleSize() > command.quota()) {
            throw new InvalidEventInputException("quota must not be smaller than the bundle size");
        }
        if (command.quota() == current) {
            return ticketType; // nothing to change: no write, no audit
        }
        ticketType.setQuota(command.quota());
        TicketType saved = ticketTypeRepositoryPort.save(ticketType);
        var fact = AuditFact.success("TICKET_TYPE_QUOTA_CHANGED", audit.currentActor(), "TICKET_TYPE", saved.getTicketTypeId())
                .scope(saved.getEventId()).before("quota", current).after("quota", saved.getQuota());
        if (reason != null && !reason.isEmpty()) {
            fact.metadata("reason", reason);
        }
        audit.record(fact.build()); // same transaction, last statement; the event and ticket type locks were taken first
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<TicketType> listTicketTypesForEvent(UUID eventId) {
        return ticketTypeRepositoryPort.findByEventId(eventId);
    }
}
