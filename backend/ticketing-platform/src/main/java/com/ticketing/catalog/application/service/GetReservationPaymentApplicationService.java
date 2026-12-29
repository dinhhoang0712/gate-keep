package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.GetReservationPaymentUseCase;
import com.ticketing.catalog.application.port.RefundFacts;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.application.port.ReservationPayment;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.domain.exception.ReservationNotFoundException;
import com.ticketing.catalog.domain.exception.ReservationNotPayableException;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GetReservationPaymentApplicationService implements GetReservationPaymentUseCase {

    private final TicketRepositoryPort ticketRepositoryPort;
    private final EventRepositoryPort eventRepositoryPort;
    private final java.time.Clock clock;

    @Override
    public ReservationPayment getPayableReservation(UUID reservationId, String requesterEmail) {
        List<Ticket> all = ownedTickets(reservationId, requesterEmail);
        List<Ticket> reserved = all.stream().filter(t -> t.getStatus() == TicketStatus.RESERVED).toList();
        if (reserved.isEmpty()) {
            throw new ReservationNotPayableException(reservationId, "already " + all.get(0).getStatus());
        }
        if (eventCancelled(reserved.get(0).getEventId())) {
            throw new ReservationNotPayableException(reservationId, "the event was cancelled");
        }
        Instant now = clock.instant();
        if (reserved.stream().anyMatch(t -> t.getReservationExpiresAt() != null && !now.isBefore(t.getReservationExpiresAt()))) {
            throw new ReservationNotPayableException(reservationId, "the reservation has expired");
        }

        Instant expiresAt = reserved.stream().map(Ticket::getReservationExpiresAt).filter(java.util.Objects::nonNull)
                .min(Instant::compareTo).orElse(null);
        return new ReservationPayment(reservationId, reserved.stream().mapToLong(Ticket::getPriceCents).sum(), reserved.size(), expiresAt);
    }

    /** Deliberately ignores the expiry time: while a payment is pending the sweep leaves the
     * reservation RESERVED, so a confirmed payment that lands a moment after the hold lapsed must
     * still be honoured - the buyer already paid. Only a reservation that is no longer RESERVED
     * (cancelled by a failure) cannot be. */
    @Override
    public boolean isPayable(UUID reservationId) {
        if (!ticketRepositoryPort.hasReservedTickets(reservationId)) {
            return false;
        }
        // RB-1: a settlement landing for a cancelled event is not fulfillable - payment records it as REFUND_REQUIRED.
        return ticketRepositoryPort.findEventIdByReservationId(reservationId).map(id -> !eventCancelled(id)).orElse(true);
    }

    @Override
    public RefundFacts refundFacts(UUID reservationId) {
        List<Ticket> tickets = ticketRepositoryPort.findByReservationId(reservationId);
        var event = tickets.isEmpty() ? java.util.Optional.<com.ticketing.catalog.domain.model.Event>empty()
                : eventRepositoryPort.findByEventId(tickets.get(0).getEventId());
        return new RefundFacts(event.map(e -> e.getStartsAt()).orElse(null),
                event.map(e -> e.getStatus() == EventStatus.CANCELLED).orElse(false),
                tickets.stream().map(t -> new RefundFacts.TicketFact(t.getTicketId(), t.getStatus().name())).toList());
    }

    private boolean eventCancelled(UUID eventId) {
        return eventRepositoryPort.findByEventId(eventId).map(e -> e.getStatus() == EventStatus.CANCELLED).orElse(false);
    }

    /** New-payment entry: event FOR SHARE first (L1), then the reservation anchor (L2). */
    @Override
    @Transactional
    public void lockReservationForNewPayment(UUID reservationId) {
        ticketRepositoryPort.findEventIdByReservationId(reservationId).ifPresent(eventRepositoryPort::lockShared);
        ticketRepositoryPort.lockReservation(reservationId);
    }

    /** Same order as {@link #lockReservationForNewPayment}: G shared + L1 FOR SHARE, then L2 (BATCH-08 GAP-2 serialisation against offline designation/snapshot). */
    @Override
    @Transactional
    public void lockReservationForUsageDecision(UUID reservationId) {
        ticketRepositoryPort.findEventIdByReservationId(reservationId).ifPresent(eventRepositoryPort::lockShared);
        ticketRepositoryPort.lockReservation(reservationId);
    }

    @Override
    @Transactional
    public void lockReservation(UUID reservationId) {
        ticketRepositoryPort.lockReservation(reservationId);
    }

    @Override
    public void assertReservationOwnedBy(UUID reservationId, String requesterEmail) {
        ownedTickets(reservationId, requesterEmail);
    }

    private List<Ticket> ownedTickets(UUID reservationId, String requesterEmail) {
        List<Ticket> all = ticketRepositoryPort.findByReservationId(reservationId);
        boolean mine = !all.isEmpty() && all.stream()
                .allMatch(t -> t.getOwnerEmail() != null && t.getOwnerEmail().equalsIgnoreCase(requesterEmail));
        if (!mine) {
            throw new ReservationNotFoundException(reservationId); // same answer for "missing" and "not yours"
        }
        return all;
    }
}
