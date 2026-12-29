package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.ReservationResult;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.application.port.WaitlistRepositoryPort;
import com.ticketing.catalog.domain.event.WaitlistOfferedEvent;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.catalog.domain.model.WaitlistEntry;
import com.ticketing.catalog.domain.model.WaitlistStatus;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Turns freed-up quota into offers. Each method is its own transaction and is called from the
 * scheduled job (a different bean, so the transactional proxy applies): a failed attempt rolls back
 * cleanly and the job simply moves on to the next entry.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class WaitlistPromotionService {

    private final WaitlistRepositoryPort waitlistRepositoryPort;
    private final TicketRepositoryPort ticketRepositoryPort;
    private final TicketTypeRepositoryPort ticketTypeRepositoryPort;
    private final EventRepositoryPort eventRepositoryPort;
    private final ReserveTicketUseCase reserveTicketUseCase;
    private final OutboxEventPublisherPort outboxEventPublisherPort;
    private final AuditPort audit;

    /** Ticket types that have someone waiting. */
    @Transactional(readOnly = true)
    public List<UUID> ticketTypesWithWaiting() {
        return waitlistRepositoryPort.findTicketTypeIdsWithWaiting();
    }

    /** Oldest first. */
    @Transactional(readOnly = true)
    public List<WaitlistEntry> waiting(UUID ticketTypeId) {
        return waitlistRepositoryPort.findWaiting(ticketTypeId);
    }

    /**
     * Gives this entry a reservation if the quota now covers it. Throws (rolling back, nothing changed)
     * when it does not fit or the hold cannot be made - the caller decides whether that means "try the next
     * entry" or "give up on this one".
     *
     * @return false if the entry is no longer WAITING (cancelled, or taken by another instance)
     */
    @Transactional
    public boolean promote(UUID entryId) {
        var locked = waitlistRepositoryPort.findByEntryIdForUpdateSkipLocked(entryId)
                .filter(e -> e.getStatus() == WaitlistStatus.WAITING);
        if (locked.isEmpty()) {
            return false;
        }
        WaitlistEntry entry = locked.get();
        ReservationResult reservation = reserveTicketUseCase.reserveTickets(new ReserveTicketCommand(
                entry.getOwnerEmail(), entry.getTicketTypeId(), entry.getQuantity(), entry.getHolderName(), entry.getHolderEmail(), null, true));

        Instant expiresAt = reservation.tickets().get(0).getReservationExpiresAt();
        entry.setStatus(WaitlistStatus.OFFERED);
        entry.setReservationId(reservation.reservationId());
        entry.setOfferedAt(Instant.now());
        waitlistRepositoryPort.save(entry);

        TicketType type = ticketTypeRepositoryPort.findByTicketTypeId(entry.getTicketTypeId()).orElseThrow();
        String eventName = eventRepositoryPort.findByEventId(type.getEventId()).map(e -> e.getName()).orElse("your event");
        outboxEventPublisherPort.publish(entry.getEntryId().toString(), "waitlist-offered", "waitlist-offered",
                new WaitlistOfferedEvent(UUID.randomUUID(), entry.getEntryId(), entry.getHolderName(), entry.getHolderEmail(),
                        reservation.reservationId(), eventName, reservation.tickets().size(), expiresAt));
        audit.record(AuditFact.success("WAITLIST_ENTRY_CHANGED", audit.currentActor(), "WAITLIST_ENTRY", entry.getEntryId()).scope(type.getEventId())
                .before("status", WaitlistStatus.WAITING).after("status", WaitlistStatus.OFFERED)
                .metadata("ticket_type_id", entry.getTicketTypeId(), "quantity", entry.getQuantity()).build());
        log.info("Waitlist entry {} offered reservation {}", entry.getEntryId(), reservation.reservationId());
        return true;
    }

    /** The entry can never be fulfilled (event closed, account over its hold cap...): take it off the list. */
    @Transactional
    public void giveUp(UUID entryId, String reason) {
        // L0: lock the entry so a concurrent leave/promote cannot be overwritten with a stale status.
        waitlistRepositoryPort.findByEntryIdForUpdate(entryId).filter(e -> e.getStatus() == WaitlistStatus.WAITING).ifPresent(e -> {
            e.setStatus(WaitlistStatus.EXPIRED);
            e.setFailureReason(reason.length() > 250 ? reason.substring(0, 250) : reason);
            waitlistRepositoryPort.save(e);
            audit.record(AuditFact.success("WAITLIST_ENTRY_CHANGED", audit.currentActor(), "WAITLIST_ENTRY", e.getEntryId())
                    .before("status", WaitlistStatus.WAITING).after("status", WaitlistStatus.EXPIRED)
                    .metadata("ticket_type_id", e.getTicketTypeId(), "quantity", e.getQuantity()).build());
        });
    }

    /** Offers settle one way or the other: paid (CONVERTED) or lapsed/cancelled unpaid (EXPIRED). */
    @Transactional
    public int settleOffers() {
        int settled = 0;
        for (UUID entryId : waitlistRepositoryPort.findEntryIdsByStatus(WaitlistStatus.OFFERED)) {
            // L0 before looking at the hold: a leave() in flight must not be overwritten by this sweep.
            WaitlistEntry entry = waitlistRepositoryPort.findByEntryIdForUpdate(entryId)
                    .filter(e -> e.getStatus() == WaitlistStatus.OFFERED).orElse(null);
            if (entry == null) {
                continue;
            }
            List<Ticket> tickets = ticketRepositoryPort.findByReservationId(entry.getReservationId());
            boolean anyIssued = tickets.stream().anyMatch(t -> t.getStatus() == TicketStatus.ISSUED);
            boolean stillHeld = tickets.stream().anyMatch(t -> t.getStatus() == TicketStatus.RESERVED);
            if (anyIssued) {
                entry.setStatus(WaitlistStatus.CONVERTED);
            } else if (!stillHeld) {
                entry.setStatus(WaitlistStatus.EXPIRED);
                entry.setFailureReason("offer not paid in time");
            } else {
                continue;
            }
            waitlistRepositoryPort.save(entry);
            audit.record(AuditFact.success("WAITLIST_ENTRY_CHANGED", audit.currentActor(), "WAITLIST_ENTRY", entry.getEntryId())
                    .before("status", WaitlistStatus.OFFERED).after("status", entry.getStatus())
                    .metadata("ticket_type_id", entry.getTicketTypeId(), "quantity", entry.getQuantity()).build());
            settled++;
        }
        return settled;
    }
}
