package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.ConfirmReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.application.port.QrPayloadSignerPort;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.domain.event.TicketIssuedEvent;
import com.ticketing.catalog.domain.exception.TicketTypeNotFoundException;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketQrClaims;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.catalog.domain.model.TicketType;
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
 * Resolves a reservation on payment success: every ticket in the reservation group transitions
 * RESERVED -> ISSUED, gets its QR payload signed for the first time (signing happens here, not at
 * reserve time - see {@link ReserveTicketApplicationService}), and the ticket type's held quota
 * moves from {@code reservedCount} to {@code issuedCount}.
 * <p>
 * Idempotent by construction: filters for tickets still in {@code RESERVED} and no-ops if none
 * remain (already confirmed by an earlier delivery of the same event, or cancelled/expired out
 * from under a very late redelivery) - this is what lets {@code PaymentEventListener} rely on
 * plain at-least-once Kafka delivery with no separate event-id dedup table.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class ConfirmReservationApplicationService implements ConfirmReservationUseCase {

    private final TicketRepositoryPort ticketRepositoryPort;
    private final TicketTypeRepositoryPort ticketTypeRepositoryPort;
    private final QrPayloadSignerPort qrPayloadSignerPort;
    private final OutboxEventPublisherPort outboxEventPublisherPort;
    private final ReservationPaymentGuardPort paymentGuard;
    private final EventRepositoryPort eventRepositoryPort;
    private final CancelReservationUseCase cancelReservationUseCase;
    private final AuditPort audit;

    @Override
    public void confirmReservation(ConfirmReservationCommand command) {
        // Lock order L1 -> L2: read the event id unlocked, take the event FOR SHARE, then the reservation anchor.
        var eventId = ticketRepositoryPort.findEventIdByReservationId(command.reservationId());
        var event = eventId.flatMap(eventRepositoryPort::lockShared);
        ticketRepositoryPort.lockReservation(command.reservationId());
        if (!paymentGuard.allowsIssuing(command.reservationId())) {
            return;
        }
        List<Ticket> allTickets = ticketRepositoryPort.findByReservationId(command.reservationId());
        List<Ticket> reservedTickets = allTickets.stream()
                .filter(ticket -> ticket.getStatus() == TicketStatus.RESERVED)
                .toList();
        if (event.isPresent() && event.get().getStatus() == EventStatus.CANCELLED && !reservedTickets.isEmpty()
                && allTickets.stream().noneMatch(t -> t.getStatus() == TicketStatus.ISSUED)) {
            // RB-1: the event was cancelled before fulfilment. Never grant admission rights for it.
            resolveUnfulfilledPayment(command);
            return;
        }
        if (reservedTickets.isEmpty()) {
            log.info("Reservation {} has no tickets still RESERVED - already resolved or unknown, ignoring",
                    command.reservationId());
            return;
        }

        UUID ticketTypeId = reservedTickets.get(0).getTicketTypeId();
        TicketType ticketType = ticketTypeRepositoryPort.findByTicketTypeIdForUpdate(ticketTypeId)
                .orElseThrow(() -> new TicketTypeNotFoundException(ticketTypeId));

        Instant issuedAt = Instant.now();
        for (Ticket ticket : reservedTickets) {
            issueOne(ticket, issuedAt);
        }

        ticketType.setReservedCount(ticketType.getReservedCount() - reservedTickets.size());
        ticketType.setIssuedCount(ticketType.getIssuedCount() + reservedTickets.size());
        ticketTypeRepositoryPort.save(ticketType);

        // AE-RSV-002 / AE-TKT-001: same transaction, last statements (after every lock). Deterministic ids: a redelivered payment event
        // finds nothing RESERVED any more and returns earlier, and a second path could not create a second record anyway.
        var actor = audit.currentActor();
        UUID eventScope = reservedTickets.get(0).getEventId();
        audit.recordOnce(AuditIds.transition("RESERVATION", command.reservationId(), "CONFIRMED"),
                AuditFact.success("RESERVATION_CONFIRMED", actor, "RESERVATION", command.reservationId()).scope(eventScope)
                        .before("status", TicketStatus.RESERVED).after("status", TicketStatus.ISSUED).metadata("ticket_count", reservedTickets.size()).build());
        for (Ticket t : reservedTickets) {
            audit.recordOnce(AuditIds.transition("TICKET", t.getTicketId(), "ISSUED"),
                    AuditFact.success("TICKET_ISSUED", actor, "TICKET", t.getTicketId()).scope(t.getEventId())
                            .after("status", TicketStatus.ISSUED, "source", t.getSource())
                            .metadata("reservation_id", command.reservationId(), "ticket_type_id", t.getTicketTypeId()).build());
        }

        log.info("Confirmed reservation {} - issued {} ticket(s)", command.reservationId(), reservedTickets.size());
    }

    private void resolveUnfulfilledPayment(ConfirmReservationCommand command) {
        if (paymentGuard.markCapturedForRefund(command.reservationId(), "event cancelled before fulfilment")) {
            // Durable obligation recorded; the payment no longer protects the hold, so the expiry job releases it.
            log.warn("Reservation {} is captured but its event was cancelled - payment marked REFUND_REQUIRED", command.reservationId());
        } else {
            // Nothing was captured (FREE): simply release the held tickets.
            cancelReservationUseCase.cancelReservation(new CancelReservationCommand(
                    command.reservationId(), "event cancelled before fulfilment", true));
        }
    }

    private void issueOne(Ticket ticket, Instant issuedAt) {
        TicketQrClaims claims = new TicketQrClaims(
                ticket.getTicketId(),
                ticket.getEventId(),
                ticket.getTicketTypeId(),
                ticket.getValidFrom().getEpochSecond(),
                ticket.getValidUntil().getEpochSecond(),
                issuedAt.getEpochSecond(),
                ticket.getMaxEntries());
        String qrPayload = qrPayloadSignerPort.sign(claims);

        ticket.setStatus(TicketStatus.ISSUED);
        ticket.setIssuedAt(issuedAt);
        ticket.setQrPayload(qrPayload);
        ticketRepositoryPort.save(ticket);

        outboxEventPublisherPort.publish(
                ticket.getTicketId().toString(),
                "ticket-issued",
                "ticket-issued",
                new TicketIssuedEvent(
                        UUID.randomUUID(),
                        ticket.getTicketId(),
                        ticket.getEventId(),
                        ticket.getTicketTypeId(),
                        ticket.getHolderName(),
                        ticket.getHolderEmail(),
                        qrPayload,
                        ticket.getValidFrom(),
                        ticket.getValidUntil(),
                        issuedAt));
    }
}
