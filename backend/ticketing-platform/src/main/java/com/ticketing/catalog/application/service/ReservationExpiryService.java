package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.CancelOutcome;
import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.ReservationLockPort;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort.HoldCandidate;
import com.ticketing.catalog.application.port.TicketRepositoryPort;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Releases holds that are no longer owed to anyone, one reservation per transaction (a failing item never blocks
 * the others). Lock order: Event FOR SHARE (G/L1) -> reservation anchor (L2) -> ticket type (L3) -> coupon (L4), the
 * same as Confirm. The business time is read only after the locks are held, expiry is exclusive
 * ({@code now >= expiresAt}), and PENDING/COMPLETED payments are never released here.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ReservationExpiryService {

    public enum Result { RELEASED, SKIPPED_NOT_ELIGIBLE, SKIPPED_PROTECTED, SKIPPED_NOTHING_HELD }

    private final TicketRepositoryPort ticketRepositoryPort;
    private final EventRepositoryPort eventRepositoryPort;
    private final CancelReservationUseCase cancelReservationUseCase;
    private final ReservationPaymentGuardPort paymentGuard;
    private final ReservationLockPort locks;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<HoldCandidate> candidates(long afterAnchorId, int limit) {
        return paymentGuard.findReleasableHolds(clock.instant(), afterAnchorId, limit);
    }

    @Transactional
    public Result releaseIfEligible(UUID reservationId) {
        locks.applyLockTimeout();
        var eventId = ticketRepositoryPort.findEventIdByReservationId(reservationId);
        if (eventId.isEmpty()) {
            return Result.SKIPPED_NOTHING_HELD;
        }
        var event = eventRepositoryPort.lockShared(eventId.get());
        ticketRepositoryPort.lockReservation(reservationId);
        List<Ticket> held = ticketRepositoryPort.findByReservationId(reservationId).stream()
                .filter(t -> t.getStatus() == TicketStatus.RESERVED).toList();
        if (held.isEmpty()) {
            return Result.SKIPPED_NOTHING_HELD;
        }
        Instant now = clock.instant(); // after the locks: the decision uses the time at which the state is frozen
        boolean eventCancelled = event.map(e -> e.getStatus() == EventStatus.CANCELLED).orElse(false);
        boolean lapsed = held.stream().allMatch(t -> t.getReservationExpiresAt() != null && !now.isBefore(t.getReservationExpiresAt()));
        if (!eventCancelled && !lapsed) {
            return Result.SKIPPED_NOT_ELIGIBLE;
        }
        CancelOutcome outcome = cancelReservationUseCase.cancelReservation(new CancelReservationCommand(
                reservationId, eventCancelled ? "event cancelled" : "reservation expired"));
        return switch (outcome) {
            case CANCELLED -> Result.RELEASED;
            case PROTECTED -> Result.SKIPPED_PROTECTED;
            case NOTHING_TO_RELEASE -> Result.SKIPPED_NOTHING_HELD;
        };
    }
}
