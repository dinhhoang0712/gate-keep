package com.ticketing.catalog.infrastructure.scheduling;

import com.ticketing.catalog.application.port.ConfirmReservationCommand;
import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.port.RefundReservationUseCase;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort.ReservationCandidate;
import com.ticketing.catalog.application.service.ReservationExpiryService;
import com.ticketing.shared.application.IdBatchCursor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Sweeps RESERVED tickets whose reservation window lapsed with no payment outcome ever arriving
 * (an abandoned checkout) and cancels them, releasing their held quota - the exact same {@link
 * CancelReservationUseCase} a payment-failed event triggers, just fired by a clock instead of a
 * message, with a reason string that says so.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ExpireReservationsJob {

    private static final int RECOVERY_BATCH_SIZE = 32;
    private final ReservationExpiryService expiry;
    private final ReservationPaymentGuardPort payments;
    private final ConfirmReservationUseCase confirmReservation;
    private final RefundReservationUseCase refundReservation;
    private final IdBatchCursor issuanceCursor = new IdBatchCursor(RECOVERY_BATCH_SIZE);
    private final IdBatchCursor revocationCursor = new IdBatchCursor(RECOVERY_BATCH_SIZE);

    @org.springframework.beans.factory.annotation.Value("${ticketing.reservation.expiry-batch-size:50}")
    private int batchSize = 50;

    @org.springframework.beans.factory.annotation.Value("${ticketing.reservation.expiry-max-batches-per-run:20}")
    private int maxBatchesPerRun = 20;

    /** {@code ticketing.reservation.expiry.enabled=false} switches off only the expiry sweep below (default true = unchanged); payment recovery keeps running. */
    @org.springframework.beans.factory.annotation.Value("${ticketing.reservation.expiry.enabled:true}")
    private boolean expiryEnabled = true;

    /** Bounded, keyset-paged sweep; each hold is released in its own transaction and a failing one never blocks the rest. */
    @Scheduled(fixedDelay = 60_000)
    public void expireStaleReservations() {
        if (!expiryEnabled) {
            return;
        }
        int released = 0;
        int skipped = 0;
        int failed = 0;
        long after = 0;
        for (int batch = 0; batch < maxBatchesPerRun; batch++) {
            var candidates = expiry.candidates(after, batchSize);
            if (candidates.isEmpty()) {
                break;
            }
            for (var candidate : candidates) {
                after = Math.max(after, candidate.anchorId());
                try {
                    if (expiry.releaseIfEligible(candidate.reservationId()) == ReservationExpiryService.Result.RELEASED) {
                        released++;
                    } else {
                        skipped++;
                    }
                } catch (RuntimeException e) {
                    failed++;
                    log.warn("Could not release reservation {}", candidate.reservationId(), e);
                }
            }
            if (candidates.size() < batchSize) {
                break;
            }
        }
        if (released + skipped + failed > 0) {
            log.info("Expiry sweep: released {}, skipped {}, failed {}", released, skipped, failed);
        }
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000, scheduler = "catalogRecoveryScheduler")
    public synchronized void reconcileTicketState() {
        // Allow the normal Kafka listener to handle fresh completions. These calls take the same
        // reservation lock and are safe even if Kafka delivers an event at the same time.
        Instant completedBefore = Instant.now().minusSeconds(60);
        var paid = issuanceCursor.next(payments::latestPaymentId,
                (after, through, limit) -> payments.findPaidReservationsAwaitingIssuance(completedBefore, after, through, limit),
                ReservationCandidate::paymentId);
        for (var candidate : paid) {
            UUID reservationId = candidate.reservationId();
            try {
                confirmReservation.confirmReservation(new ConfirmReservationCommand(reservationId));
            } catch (RuntimeException e) {
                log.warn("Could not issue paid reservation {}", reservationId, e);
            }
        }
        var refunded = revocationCursor.next(payments::latestPaymentId, payments::findRefundedReservationsAwaitingRevocation,
                ReservationCandidate::paymentId);
        for (var candidate : refunded) {
            UUID reservationId = candidate.reservationId();
            try {
                refundReservation.refundReservation(reservationId);
            } catch (RuntimeException e) {
                log.warn("Could not revoke refunded reservation {}", reservationId, e);
            }
        }
    }
}
