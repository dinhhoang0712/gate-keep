package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.QrPayloadSignerPort;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.application.port.TransferTicketCommand;
import com.ticketing.catalog.application.port.TransferTicketUseCase;
import com.ticketing.catalog.domain.event.TicketIssuedEvent;
import com.ticketing.catalog.domain.event.TicketVoidedEvent;
import com.ticketing.catalog.domain.exception.EventNotFoundException;
import com.ticketing.catalog.domain.exception.TicketNotFoundException;
import com.ticketing.catalog.domain.exception.TicketNotTransferableException;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketQrClaims;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import com.ticketing.shared.application.port.TicketUsagePort;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Why a transfer issues a new ticket instead of just changing the owner: the QR carries no owner,
 * so re-pointing the same ticket would leave the previous holder's copy (a screenshot, a forward)
 * fully valid and racing the new holder at the gate. A fresh ticket id means a fresh signature, and
 * voiding the old id kills every copy of the old QR.
 * <p>
 * Race with the gate: {@link TicketUsagePort#voidIfUnused} takes the same per-ticket lock the
 * check-in insert takes, so a scan landing at the same moment is serialised - either it was first
 * (the transfer is refused: "already used") or it comes after the commit and is rejected as voided.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class TransferTicketApplicationService implements TransferTicketUseCase {

    private final TicketRepositoryPort ticketRepositoryPort;
    private final EventRepositoryPort eventRepositoryPort;
    private final QrPayloadSignerPort qrPayloadSignerPort;
    private final OutboxEventPublisherPort outboxEventPublisherPort;
    private final TicketUsagePort ticketUsagePort;
    private final com.ticketing.shared.application.port.RefundClaimGuardPort refundClaims;
    private final Clock clock;
    private final AuditPort audit;

    /** A ticket may change hands this many times in total (BA PD-06 default 2; the database CHECK caps it at 2). 0 disables transfers. */
    @Value("${ticketing.transfer.max-per-ticket:2}")
    private int maxTransfers;

    /** No transfers this close to the start - the organizer has the final guest list by then. */
    @Value("${ticketing.transfer.cutoff-minutes-before-start:60}")
    private long cutoffMinutes;

    @Override
    public Ticket transferTicket(TransferTicketCommand command) {
        String to = command.toEmail().trim().toLowerCase();
        // Lock order L1 -> L2 (as ConfirmReservation): the event row is taken FOR SHARE first, so a concurrent cancellation
        // (exclusive) either commits before we validate - we then see CANCELLED - or waits until this transfer commits.
        // Scalar lookups only: no Ticket entity may enter the persistence context before the row lock below.
        var reservationId = ticketRepositoryPort.findReservationIdByTicketId(command.ticketId());
        var lockedEvent = ticketRepositoryPort.findEventIdByTicketId(command.ticketId()).flatMap(eventRepositoryPort::lockShared); // G shared + L1 for every ticket, guest tickets included (D-B08-18)
        reservationId.ifPresent(ticketRepositoryPort::lockReservation);
        Ticket old = ticketRepositoryPort.findByTicketIdForUpdate(command.ticketId())
                .orElseThrow(() -> new TicketNotFoundException(command.ticketId()));
        if (old.getOwnerEmail() == null || !old.getOwnerEmail().equalsIgnoreCase(command.requesterEmail())) {
            throw new TicketNotFoundException(command.ticketId()); // not yours looks like missing
        }
        // Both this path and a refund claim hold the reservation anchor (L2), so this read cannot race a claim's commit.
        if (old.getReservationId() != null && refundClaims.hasActiveRefundClaim(old.getReservationId())) {
            throw new TicketNotTransferableException(TicketNotTransferableException.REFUND_IN_PROGRESS,
                    "A refund is in progress for this order; the ticket cannot be transferred");
        }
        if (old.getStatus() != TicketStatus.ISSUED) {
            throw new TicketNotTransferableException(TicketNotTransferableException.NOT_ISSUED,
                    "Only a valid (ISSUED) ticket can be transferred; this one is " + old.getStatus());
        }
        if (maxTransfers <= 0) {
            throw new TicketNotTransferableException(TicketNotTransferableException.TRANSFERS_DISABLED, "Ticket transfers are disabled");
        }
        if (old.getTransferCount() >= maxTransfers) {
            throw new TicketNotTransferableException(TicketNotTransferableException.TRANSFER_LIMIT,
                    "This ticket has already been transferred the maximum number of times (" + maxTransfers + ")");
        }
        if (to.equalsIgnoreCase(old.getOwnerEmail())) {
            throw new TicketNotTransferableException(TicketNotTransferableException.SELF_TRANSFER, "The ticket already belongs to that account");
        }
        var event = lockedEvent.or(() -> eventRepositoryPort.findByEventId(old.getEventId()))
                .orElseThrow(() -> new EventNotFoundException(old.getEventId()));
        if (event.getStatus() == EventStatus.CANCELLED) {
            throw new TicketNotTransferableException(TicketNotTransferableException.EVENT_CANCELLED, "The event was cancelled; its tickets cannot be transferred");
        }
        Instant now = clock.instant();
        // PD-06: transfers are allowed only while now < startsAt - cutoff; the boundary instant itself is closed.
        if (!now.isBefore(event.getStartsAt().minus(Duration.ofMinutes(cutoffMinutes)))) {
            throw new TicketNotTransferableException(TicketNotTransferableException.TRANSFER_CLOSED, "Transfers are closed for this event");
        }
        if (ticketUsagePort.hasAcceptedAdmission(old.getTicketId())) {
            throw new TicketNotTransferableException(TicketNotTransferableException.ALREADY_USED, "This ticket has already been used to enter");
        }
        // D-15: if scans of this ticket may exist that the server cannot see (offline admission), usage is unknown, not "unused".
        if (!ticketUsagePort.usageEstablishable(java.util.List.of(old.getTicketId()))) {
            throw new TicketNotTransferableException(TicketNotTransferableException.USAGE_UNCERTAIN,
                    "Gate admission may be in progress for this event; the ticket cannot be transferred right now");
        }
        if (!ticketUsagePort.voidIfUnused(old.getTicketId(), "transferred")) {
            throw new TicketNotTransferableException(TicketNotTransferableException.ALREADY_USED, "This ticket has already been used to enter");
        }

        old.setStatus(TicketStatus.TRANSFERRED);
        old.setStatusReason("transferred"); // no recipient identity in a field the previous owner can read
        // Flushed before the replacement is inserted: the database allows one ISSUED ticket per lineage.
        ticketRepositoryPort.saveAndFlush(old);
        outboxEventPublisherPort.publish(old.getTicketId().toString(), "ticket-voided", "ticket-voided",
                new TicketVoidedEvent(UUID.randomUUID(), old.getTicketId(), old.getEventId(), TicketStatus.TRANSFERRED.name(),
                        "transferred to another account", now, old.getHolderName(), old.getHolderEmail()));

        UUID newId = UUID.randomUUID();
        String qr = qrPayloadSignerPort.sign(new TicketQrClaims(newId, old.getEventId(), old.getTicketTypeId(),
                old.getValidFrom().getEpochSecond(), old.getValidUntil().getEpochSecond(), now.getEpochSecond(), old.getMaxEntries()));
        Ticket created = ticketRepositoryPort.save(Ticket.builder()
                .ticketId(newId)
                .ticketTypeId(old.getTicketTypeId())
                .eventId(old.getEventId())
                .ownerEmail(to)
                .holderName(command.holderName() != null && !command.holderName().isBlank() ? command.holderName().trim() : null)
                .holderEmail(to)
                .status(TicketStatus.ISSUED)
                // Same reservation: a later refund of the original payment voids whichever ticket is currently valid.
                .reservationId(old.getReservationId())
                .issuedAt(now)
                .validFrom(old.getValidFrom())
                .validUntil(old.getValidUntil())
                .qrPayload(qr)
                .createdAt(now)
                .source("TRANSFER")
                .transferredFrom(old.getTicketId())
                .rootTicketId(old.getRootTicketId() != null ? old.getRootTicketId() : old.getTicketId())
                .transferCount(old.getTransferCount() + 1)
                .maxEntries(old.getMaxEntries())
                .priceCents(old.getPriceCents()) // shown to the new holder; revenue counts only source=PURCHASE tickets
                .build());
        outboxEventPublisherPort.publish(newId.toString(), "ticket-issued", "ticket-issued",
                new TicketIssuedEvent(UUID.randomUUID(), newId, created.getEventId(), created.getTicketTypeId(),
                        created.getHolderName(), created.getHolderEmail(), qr, created.getValidFrom(), created.getValidUntil(), now));

        // AE-TKT-003 / AE-TKT-001: same transaction, last statements. The recipient's identity is never copied into the events.
        var actor = audit.currentActor();
        audit.recordOnce(AuditIds.transition("TICKET", old.getTicketId(), "TRANSFERRED"),
                AuditFact.success("TICKET_TRANSFERRED", actor, "TICKET", old.getTicketId()).scope(old.getEventId())
                        .before("status", TicketStatus.ISSUED).after("status", TicketStatus.TRANSFERRED)
                        .metadata("new_ticket_id", newId, "transfer_count", created.getTransferCount()).build());
        audit.recordOnce(AuditIds.transition("TICKET", newId, "ISSUED"),
                AuditFact.success("TICKET_ISSUED", actor, "TICKET", newId).scope(created.getEventId())
                        .after("status", TicketStatus.ISSUED, "source", created.getSource())
                        .metadata("reservation_id", created.getReservationId(), "ticket_type_id", created.getTicketTypeId()).build());
        log.info("Ticket {} transferred -> new ticket {} (lineage root {}, transfer {})", old.getTicketId(), newId, created.getRootTicketId(), created.getTransferCount());
        return created;
    }
}
