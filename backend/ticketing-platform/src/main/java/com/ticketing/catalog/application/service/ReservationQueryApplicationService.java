package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.BuyerCancelReservationUseCase;
import com.ticketing.catalog.application.port.CancelOutcome;
import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.GetReservationUseCase;
import com.ticketing.catalog.application.port.ReservationLockPort;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort;
import com.ticketing.catalog.application.port.ReservationView;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.domain.exception.ReservationNotCancellableException;
import com.ticketing.catalog.domain.exception.ReservationNotFoundException;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Reservation detail (D-08) and buyer cancellation (D-01). Authorization is by ticket ownership, never by role. */
@Service
@RequiredArgsConstructor
public class ReservationQueryApplicationService implements GetReservationUseCase, BuyerCancelReservationUseCase {

    private final TicketRepositoryPort ticketRepositoryPort;
    private final TicketTypeRepositoryPort ticketTypeRepositoryPort;
    private final EventRepositoryPort eventRepositoryPort;
    private final CancelReservationUseCase cancelReservationUseCase;
    private final ReservationPaymentGuardPort paymentGuard;
    private final ReservationLockPort locks;
    private final Clock clock;

    @Override
    @Transactional(readOnly = true)
    public ReservationView getReservation(UUID reservationId, String requesterEmail) {
        List<Ticket> all = ownedTickets(reservationId, requesterEmail);
        Instant now = clock.instant();
        List<Ticket> held = all.stream().filter(t -> t.getStatus() == TicketStatus.RESERVED).toList();
        Optional<String> payment = paymentGuard.paymentStatus(reservationId);
        UUID eventId = all.get(0).getEventId();
        UUID ticketTypeId = all.get(0).getTicketTypeId();
        boolean eventCancelled = eventRepositoryPort.findByEventId(eventId).map(e -> e.getStatus() == EventStatus.CANCELLED).orElse(false);
        boolean paymentProtects = payment.filter(s -> s.equals("PENDING") || s.equals("COMPLETED")).isPresent();

        Instant expiresAt = all.stream().map(Ticket::getReservationExpiresAt).filter(Objects::nonNull).min(Instant::compareTo).orElse(null);
        boolean lapsed = !held.isEmpty() && expiresAt != null && !now.isBefore(expiresAt);
        String status;
        if (held.isEmpty()) {
            status = all.stream().allMatch(t -> t.getStatus() == TicketStatus.CANCELLED) ? "CANCELLED" : "FULFILLED";
        } else if (payment.filter("COMPLETED"::equals).isPresent()) {
            status = "AWAITING_ISSUANCE";
        } else if (payment.filter("PENDING"::equals).isPresent()) {
            status = "PAYMENT_PENDING";
        } else if (payment.filter("REFUND_REQUIRED"::equals).isPresent()) {
            status = "REFUND_REQUIRED_UNRELEASED";
        } else if (lapsed || eventCancelled) {
            status = "EXPIRED_UNRELEASED";
        } else {
            status = "HELD";
        }
        boolean canCancel = !held.isEmpty() && !paymentProtects;
        boolean canPay = !held.isEmpty() && payment.isEmpty() && !lapsed && !eventCancelled;

        Integer quantity = ticketTypeRepositoryPort.findPreviewByTicketTypeId(ticketTypeId)
                .filter(p -> p.bundleSize() > 0 && all.size() % p.bundleSize() == 0)
                .map(p -> all.size() / p.bundleSize()).orElse(null);
        long total = all.stream().mapToLong(Ticket::getPriceCents).sum();
        return new ReservationView(reservationId, eventId, ticketTypeId, status, all.size(), quantity, total,
                expiresAt, now, payment.orElse(null), canCancel, canPay);
    }

    @Override
    @Transactional
    public void cancel(UUID reservationId, String requesterEmail) {
        locks.applyLockTimeout();
        // Ownership first (idempotent success must never leak foreign reservations) - by scalar query: loading the tickets
        // here would put stale RESERVED copies in the persistence context before the reservation lock is taken.
        if (!ticketRepositoryPort.isReservationOwnedBy(reservationId, requesterEmail)) {
            throw new ReservationNotFoundException(reservationId);
        }
        CancelOutcome outcome = cancelReservationUseCase.cancelReservation(new CancelReservationCommand(reservationId, "cancelled by buyer"));
        switch (outcome) {
            case CANCELLED -> { }
            case PROTECTED -> throw new ReservationNotCancellableException(reservationId, "a payment is in progress or already received");
            case NOTHING_TO_RELEASE -> {
                boolean neverFulfilled = ticketRepositoryPort.findByReservationId(reservationId).stream()
                        .allMatch(t -> t.getStatus() == TicketStatus.CANCELLED);
                if (!neverFulfilled) {
                    throw new ReservationNotCancellableException(reservationId, "it has already been fulfilled");
                }
            }
        }
    }

    private List<Ticket> ownedTickets(UUID reservationId, String requesterEmail) {
        List<Ticket> all = ticketRepositoryPort.findByReservationId(reservationId);
        boolean mine = !all.isEmpty() && all.stream()
                .allMatch(t -> t.getOwnerEmail() != null && t.getOwnerEmail().equalsIgnoreCase(requesterEmail));
        if (!mine) {
            throw new ReservationNotFoundException(reservationId);
        }
        return all;
    }
}
