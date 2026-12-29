package com.ticketing.catalog.application.service;

import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.application.port.VoidTicketCommand;
import com.ticketing.catalog.application.port.VoidTicketUseCase;
import com.ticketing.catalog.domain.event.TicketVoidedEvent;
import com.ticketing.catalog.domain.exception.InvalidTicketStatusTransitionException;
import com.ticketing.catalog.domain.exception.TicketNotFoundException;
import com.ticketing.catalog.domain.exception.TicketNotTransferableException;
import com.ticketing.shared.application.port.RefundClaimGuardPort;
import com.ticketing.shared.application.port.TicketUsagePort;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Manual administrative VOID: ISSUED -> VOID (BATCH-06, DEC-B06-04/06).
 * <ul>
 *   <li>REFUNDED can never be assigned here: it is the consequence of a provider-confirmed refund
 *       ({@code RefundReservationApplicationService}) only. Nobody can manufacture a refund by editing a status.</li>
 *   <li>The void takes the same per-ticket lock as a gate scan ({@link TicketUsagePort#voidIfUnused}), so it serialises with
 *       check-in; a ticket with an ACCEPTED admission is never voided as if unused, and unknown offline usage is not "unused".</li>
 *   <li>Refused while a refund claim is active (the claim owns the ticket's fate).</li>
 * </ul>
 * The {@code ticket-voided} outbox event is written in the same transaction; the gate also re-reads {@code tickets.status}
 * under its lock, so the rejection is effective at commit.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class VoidTicketApplicationService implements VoidTicketUseCase {

    private final TicketRepositoryPort ticketRepositoryPort;
    private final OutboxEventPublisherPort outboxEventPublisherPort;
    private final TicketUsagePort ticketUsagePort;
    private final RefundClaimGuardPort refundClaims;
    private final com.ticketing.catalog.application.port.ReservationPaymentGuardPort payments;
    private final AuditPort audit;
    private final com.ticketing.catalog.application.port.EventRepositoryPort eventRepositoryPort;

    @Override
    public Ticket voidTicket(VoidTicketCommand command) {
        if (command.status() == TicketStatus.REFUNDED) {
            throw new TicketNotTransferableException(TicketNotTransferableException.MANUAL_REFUNDED_NOT_ALLOWED,
                    "REFUNDED cannot be set manually; it results only from a provider-confirmed refund");
        }
        // D-B08-18: event admission gate (shared) + event FOR SHARE first, so an offline designation/snapshot serialises with this void.
        ticketRepositoryPort.findEventIdByTicketId(command.ticketId()).ifPresent(eventRepositoryPort::lockShared);
        // Same L2 -> ticket order as transfer and refund; the reservation anchor is absent for guest tickets.
        ticketRepositoryPort.findReservationIdByTicketId(command.ticketId())
                .ifPresent(ticketRepositoryPort::lockReservation);
        Ticket ticket = ticketRepositoryPort.findByTicketIdForUpdate(command.ticketId())
                .orElseThrow(() -> new TicketNotFoundException(command.ticketId()));

        // Only VOID is reachable here; TRANSFERRED only through transfer, REFUNDED only through the refund flow.
        if (command.status() != TicketStatus.VOID || !ticket.getStatus().canTransitionTo(command.status())) {
            throw new InvalidTicketStatusTransitionException(command.ticketId(), ticket.getStatus(), command.status());
        }
        if (ticket.getReservationId() != null && refundClaims.hasActiveRefundClaim(ticket.getReservationId())) {
            throw new TicketNotTransferableException(TicketNotTransferableException.REFUND_IN_PROGRESS,
                    "A refund is in progress for this order; the ticket cannot be voided");
        }
        if (ticketUsagePort.hasAcceptedAdmission(ticket.getTicketId())) {
            throw new TicketNotTransferableException(TicketNotTransferableException.ALREADY_USED, "This ticket has already been used to enter");
        }
        if (!ticketUsagePort.usageEstablishable(java.util.List.of(ticket.getTicketId()))) {
            throw new TicketNotTransferableException(TicketNotTransferableException.USAGE_UNCERTAIN,
                    "Gate admission may be in progress for this event; ticket usage cannot be established, so it cannot be voided now");
        }
        if (!ticketUsagePort.voidIfUnused(ticket.getTicketId(), command.reason())) {
            throw new TicketNotTransferableException(TicketNotTransferableException.ALREADY_USED, "This ticket has already been used to enter");
        }

        Instant changedAt = Instant.now();
        TicketStatus previousStatus = ticket.getStatus();
        ticket.setStatus(command.status());
        // Raw reason + actor are for managers only (owners get a neutral reason in TicketResponse); the actor is the audit trail.
        ticket.setStatusReason(command.actor() == null ? command.reason() : command.reason() + " [by " + command.actor() + "]");
        Ticket saved = ticketRepositoryPort.save(ticket);

        if (ticket.getReservationId() != null) { // F6-09: audited non-financial disposition for MOCK/FREE orders
            boolean fullyInactive = ticketRepositoryPort.findByReservationId(ticket.getReservationId()).stream()
                    .noneMatch(t -> t.getStatus() == TicketStatus.ISSUED || t.getStatus() == TicketStatus.RESERVED);
            payments.recordNonFinancialTicketDisposition(ticket.getReservationId(), ticket.getTicketId(),
                    command.actor() == null ? "admin" : command.actor(), command.reason(), fullyInactive);
        }

        outboxEventPublisherPort.publish(
                ticket.getTicketId().toString(),
                "ticket-voided",
                "ticket-voided",
                new TicketVoidedEvent(
                        UUID.randomUUID(),
                        ticket.getTicketId(),
                        ticket.getEventId(),
                        command.status().name(),
                        command.reason(),
                        changedAt,
                        ticket.getHolderName(),
                        ticket.getHolderEmail()));

        // AE-TKT-002: same transaction, last statement. The free-text reason stays in tickets.status_reason and is not copied.
        audit.recordOnce(AuditIds.transition("TICKET", ticket.getTicketId(), "VOID"),
                AuditFact.success("TICKET_VOIDED", audit.currentActor(), "TICKET", ticket.getTicketId()).scope(ticket.getEventId()).reason("MANUAL_VOID")
                        .before("status", previousStatus).after("status", command.status()).metadata("reservation_id", ticket.getReservationId()).build());

        log.info("Ticket {} transitioned to {} ({})", ticket.getTicketId(), command.status(), command.reason());
        return saved;
    }
}
