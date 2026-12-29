package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.application.port.WaitlistRepositoryPort;
import com.ticketing.catalog.application.port.WaitlistUseCase;
import com.ticketing.catalog.domain.exception.TicketTypeNotFoundException;
import com.ticketing.catalog.domain.exception.WaitlistEntryNotFoundException;
import com.ticketing.catalog.domain.exception.WaitlistException;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.catalog.domain.model.WaitlistEntry;
import com.ticketing.catalog.domain.model.WaitlistStatus;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class WaitlistApplicationService implements WaitlistUseCase {

    private final WaitlistRepositoryPort waitlistRepositoryPort;
    private final TicketTypeRepositoryPort ticketTypeRepositoryPort;
    private final EventRepositoryPort eventRepositoryPort;
    private final CancelReservationUseCase cancelReservationUseCase;
    private final AuditPort audit;

    /** Caps how many lines one account can stand in at once. */
    @Value("${ticketing.waitlist.max-active-per-account:5}")
    private int maxActivePerAccount;

    /** AC-WLT-01-03: one entry can never ask for more physical tickets than one account may hold (PD-01), or it could never be served. */
    @Value("${ticketing.reservation.max-active-per-email:10}")
    private int maxTicketsPerEntry;

    @Override
    public WaitlistEntry join(JoinWaitlistCommand c) {
        String owner = c.ownerEmail().trim().toLowerCase();
        // Event-first (L1 FOR SHARE) so joining cannot race a cancellation: the eventId comes from a scalar projection
        // (no TicketType entity enters the persistence context before its lock), then the ticket type is locked so the
        // sold-out check and the queue insert see the same quota (no joining a line that just emptied).
        var preview = ticketTypeRepositoryPort.findPreviewByTicketTypeId(c.ticketTypeId())
                .orElseThrow(() -> new TicketTypeNotFoundException(c.ticketTypeId()));
        var event = eventRepositoryPort.lockShared(preview.eventId())
                .orElseThrow(() -> new TicketTypeNotFoundException(c.ticketTypeId()));
        TicketType type = ticketTypeRepositoryPort.findByTicketTypeIdForUpdate(c.ticketTypeId())
                .filter(t -> t.getEventId().equals(preview.eventId()))
                .orElseThrow(() -> new TicketTypeNotFoundException(c.ticketTypeId()));
        if (!event.isOpenForSales(Instant.now())) {
            throw new WaitlistException("This event is not open for sales");
        }
        int tickets = Math.multiplyExact(c.quantity(), type.getBundleSize());
        if (tickets > maxTicketsPerEntry) {
            throw new com.ticketing.catalog.domain.exception.InvalidEventInputException(
                    "A waiting-list entry may cover at most " + maxTicketsPerEntry + " tickets (quantity x bundle size)");
        }
        int remaining = type.getQuota() - type.getIssuedCount() - type.getReservedCount();
        long ahead = waitlistRepositoryPort.sumWaitingQuantity(type.getTicketTypeId()) * type.getBundleSize();
        if (remaining - ahead >= tickets) {
            throw new WaitlistException("Tickets are available right now - reserve them instead of waiting");
        }
        if (waitlistRepositoryPort.findActive(type.getTicketTypeId(), owner).isPresent()) {
            throw new WaitlistException("You are already on the waiting list for this ticket");
        }
        if (waitlistRepositoryPort.countActiveByOwner(owner) >= maxActivePerAccount) {
            throw new WaitlistException("You can wait on at most " + maxActivePerAccount + " lists at once");
        }
        WaitlistEntry saved = waitlistRepositoryPort.save(WaitlistEntry.builder()
                .entryId(UUID.randomUUID()).ticketTypeId(type.getTicketTypeId()).ownerEmail(owner)
                .holderName(c.holderName()).holderEmail(c.holderEmail().trim().toLowerCase())
                .quantity(c.quantity()).status(WaitlistStatus.WAITING).createdAt(Instant.now()).build());
        audit.record(AuditFact.success("WAITLIST_ENTRY_CHANGED", audit.currentActor(), "WAITLIST_ENTRY", saved.getEntryId()).scope(type.getEventId())
                .after("status", WaitlistStatus.WAITING).metadata("ticket_type_id", type.getTicketTypeId(), "quantity", c.quantity()).build());
        log.info("{} joined the waitlist for ticket type {} ({} unit(s))", owner, type.getTicketTypeId(), c.quantity());
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<WaitlistEntry> listMine(String ownerEmail) {
        return waitlistRepositoryPort.findByOwner(ownerEmail.trim().toLowerCase(), 50);
    }

    @Override
    @Transactional(readOnly = true)
    public List<WaitlistRepositoryPort.WaitlistEntryDetail> listMineWithDetails(String ownerEmail) {
        return waitlistRepositoryPort.findDetailsByOwner(ownerEmail.trim().toLowerCase(), 50);
    }

    @Override
    public WaitlistEntry leave(UUID entryId, String ownerEmail) {
        // L0 first (same as promotion): lock the entry before cancelReservation takes reservation/ticket-type locks.
        WaitlistEntry entry = waitlistRepositoryPort.findByEntryIdForUpdate(entryId)
                .filter(e -> e.getOwnerEmail().equalsIgnoreCase(ownerEmail)) // not yours looks like missing
                .orElseThrow(() -> new WaitlistEntryNotFoundException(entryId));
        WaitlistStatus previous = entry.getStatus();
        if (entry.getStatus() == WaitlistStatus.WAITING) {
            entry.setStatus(WaitlistStatus.CANCELLED);
        } else if (entry.getStatus() == WaitlistStatus.OFFERED) {
            // Declining an offer gives its held tickets straight back to the next in line.
            var outcome = cancelReservationUseCase.cancelReservation(new CancelReservationCommand(entry.getReservationId(), "waitlist offer declined"));
            if (outcome == com.ticketing.catalog.application.port.CancelOutcome.PROTECTED) {
                // A payment is in flight or captured: the offer cannot be declined, and the entry must stay OFFERED.
                throw new WaitlistException("This offer is already being paid for and cannot be declined");
            }
            entry.setStatus(WaitlistStatus.CANCELLED);
        } else {
            throw new WaitlistException("This entry is already " + entry.getStatus());
        }
        WaitlistEntry saved = waitlistRepositoryPort.save(entry);
        audit.record(AuditFact.success("WAITLIST_ENTRY_CHANGED", audit.currentActor(), "WAITLIST_ENTRY", entryId)
                .before("status", previous).after("status", WaitlistStatus.CANCELLED)
                .metadata("ticket_type_id", saved.getTicketTypeId(), "quantity", saved.getQuantity()).build());
        return saved;
    }
}
