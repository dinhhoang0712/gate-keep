package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.RefundReservationUseCase;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.domain.event.TicketVoidedEvent;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import com.ticketing.shared.application.port.TicketUsagePort;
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
 * Applies a provider refund to the tickets it paid for. Quota is deliberately NOT released: a
 * refunded ticket is a terminal state exactly like a voided one, and handing the seat straight back
 * to the pool would let a refund-and-rebuy loop cycle the same capacity (and a refund is normally
 * an exceptional, admin-driven act, not a way to resell).
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class RefundReservationApplicationService implements RefundReservationUseCase {

    private final TicketRepositoryPort ticketRepositoryPort;
    private final OutboxEventPublisherPort outboxEventPublisherPort;
    private final CancelReservationUseCase cancelReservationUseCase;
    private final TicketUsagePort ticketUsage;
    private final AuditPort audit;

    @Override
    public void refundReservation(UUID reservationId) {
        ticketRepositoryPort.lockReservation(reservationId);
        List<Ticket> tickets = ticketRepositoryPort.findByReservationId(reservationId);
        if (tickets.stream().anyMatch(ticket -> ticket.getStatus() == TicketStatus.RESERVED)) {
            cancelReservationUseCase.cancelReservation(new CancelReservationCommand(reservationId, "payment refunded"));
        }
        int refunded = 0;
        Instant changedAt = Instant.now();
        String reason = "payment refunded";
        // Per-ticket advisory locks (L6) are taken one after another: always in the same order as the refund claim
        // (ticket id text), so two multi-ticket holders can never wait for each other in opposite orders.
        List<Ticket> ordered = tickets.stream().sorted(java.util.Comparator.comparing(t -> t.getTicketId().toString())).toList();
        for (Ticket ticket : ordered) {
            if (!ticket.getStatus().canTransitionTo(TicketStatus.REFUNDED)) {
                continue;
            }
            TicketStatus previousStatus = ticket.getStatus();
            ticket.setStatus(TicketStatus.REFUNDED);
            ticket.setStatusReason(reason);
            ticketUsage.voidTicket(ticket.getTicketId(), reason, changedAt);
            ticketRepositoryPort.save(ticket);
            outboxEventPublisherPort.publish(
                    ticket.getTicketId().toString(), "ticket-voided", "ticket-voided",
                    new TicketVoidedEvent(UUID.randomUUID(), ticket.getTicketId(), ticket.getEventId(),
                            TicketStatus.REFUNDED.name(), reason, changedAt,
                            ticket.getHolderName(), ticket.getHolderEmail()));
            // AE-TKT-004: same transaction as the status change; deterministic id (REFUNDED is terminal).
            audit.recordOnce(AuditIds.transition("TICKET", ticket.getTicketId(), "REFUNDED"),
                    AuditFact.success("TICKET_REFUNDED", audit.currentActor(), "TICKET", ticket.getTicketId()).scope(ticket.getEventId())
                            .before("status", previousStatus).after("status", TicketStatus.REFUNDED).metadata("reservation_id", reservationId).build());
            refunded++;
        }
        log.info("Reservation {} refunded - {} ticket(s) marked REFUNDED", reservationId, refunded);
    }
}
