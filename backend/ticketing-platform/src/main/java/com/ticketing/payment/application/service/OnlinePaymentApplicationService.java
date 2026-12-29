package com.ticketing.payment.application.service;

import com.ticketing.payment.application.port.OnlinePaymentPort;
import com.ticketing.payment.application.port.OnlinePaymentPort.ProviderTransaction;
import com.ticketing.payment.application.port.OnlinePaymentPort.TransactionState;
import com.ticketing.payment.application.port.FinancialCasePort;
import com.ticketing.payment.application.port.OnlinePaymentUseCase;
import com.ticketing.payment.application.port.ProviderEventPort;
import com.ticketing.payment.application.port.ProviderOutcomePolicy;
import com.ticketing.payment.application.port.ProviderOutcomePolicy.Verdict;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.application.port.ReservationPricingPort;
import com.ticketing.payment.domain.event.PaymentCompletedEvent;
import com.ticketing.payment.domain.event.PaymentFailedEvent;
import com.ticketing.payment.domain.exception.PaymentNotFoundException;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;

/**
 * Settles online payments. Three things can tell us the outcome - the provider's IPN, the buyer's
 * return trip (which asks the provider), and the reconciliation job (same question, on a timer) -
 * and all funnel into {@link #settle}. The first verdict closes a pending payment. A confirmed
 * charge after a failed verdict is recorded for refund without reopening the reservation.
 *
 * <p>Never trusts the browser: the return URL's query string is not used for state at all - only
 * a signed IPN or a signed query response from the provider is.
 */
@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(com.ticketing.payment.application.service.PaymentCapabilities.VNPAY_ENABLED_EXPRESSION)
@Slf4j
@Transactional
public class OnlinePaymentApplicationService implements OnlinePaymentUseCase {

    private static final Duration FAILED_WATCH = Duration.ofHours(24);
    private static final Duration FAILED_FIRST_RECHECK = Duration.ofMinutes(5);

    private final PaymentRequestRepositoryPort repository;
    private final OnlinePaymentPort provider;
    private final OutboxEventPublisherPort outbox;
    private final ReservationPricingPort reservations;
    private final TransactionOperations transactions;
    private final PaymentRefundApplicationService refunds;
    private final FinancialCasePort cases;
    private final ProviderEventPort events;
    private final Clock clock;
    private final Duration followUp;
    private final int claimBatch;
    private final String workerId = "recon-" + UUID.randomUUID().toString().substring(0, 8);

    public OnlinePaymentApplicationService(PaymentRequestRepositoryPort repository, OnlinePaymentPort provider,
                                           OutboxEventPublisherPort outbox, ReservationPricingPort reservations,
                                           TransactionOperations transactions, PaymentRefundApplicationService refunds,
                                           FinancialCasePort cases, ProviderEventPort events, Clock clock,
                                           @Value("${ticketing.payment.reconcile.follow-up-hours:6}") long followUpHours,
                                           @Value("${ticketing.payment.reconcile.batch-size:20}") int claimBatch) {
        this.repository = repository;
        this.provider = provider;
        this.outbox = outbox;
        this.reservations = reservations;
        this.transactions = transactions;
        this.refunds = refunds;
        this.cases = cases;
        this.events = events;
        this.clock = clock;
        this.followUp = Duration.ofHours(followUpHours);
        this.claimBatch = claimBatch;
    }

    // ---- IPN ----------------------------------------------------------------------------

    @Override
    public Map<String, String> handleIpn(Map<String, String> params) {
        var callback = provider.verifyCallback(params);
        if (callback.isEmpty()) {
            log.warn("IPN rejected: bad signature, wrong merchant or malformed");
            return rsp("97", "Invalid signature");
        }
        var cb = callback.get();
        var payment = repository.findByTxnRef(cb.txnRef());
        if (payment.isEmpty()) {
            return rsp("01", "Order not found");
        }
        PaymentRequest p = payment.get();
        Verdict verdict = cb.verdict();
        events.record(new ProviderEventPort.ProviderEvent(p.getPaymentRequestId(), "INBOUND_IPN", verdict.name(), cb.responseCode(),
                cb.transactionStatus(), cb.providerTxnNo(), null, cb.amountCents(), true, true, ""));
        if (p.getAmountCents() != cb.amountCents()) {
            log.error("IPN amount mismatch for {}: expected {} got {}", cb.txnRef(), p.getAmountCents(), cb.amountCents());
            if (verdict == Verdict.SUCCESS || verdict == Verdict.POSSIBLE_CAPTURE) {
                openAmountMismatch(p, cb.providerTxnNo());
            }
            return rsp("04", "Invalid amount");
        }
        boolean open = p.getStatus() == PaymentStatus.PENDING || p.getStatus() == PaymentStatus.FAILED;
        switch (verdict) {
            case SUCCESS -> {
                if (!open) {
                    return rsp("02", "Order already confirmed"); // duplicate delivery - already settled
                }
                return settle(p, true, cb.providerTxnNo(), cb.payDate(), null) ? rsp("00", "Confirm Success") : rsp("02", "Order already confirmed");
            }
            case DEFINITIVE_FAILURE -> {
                if (p.getStatus() != PaymentStatus.PENDING) {
                    return rsp("02", "Order already confirmed");
                }
                return settle(p, false, cb.providerTxnNo(), cb.payDate(), "provider code " + cb.responseCode())
                        ? rsp("00", "Confirm Success") : rsp("02", "Order already confirmed");
            }
            default -> {
                if (open) { // POSSIBLE_CAPTURE / AMBIGUOUS: never FAILED, never released; durable alert and recheck
                    observeUnresolved(p, verdict == Verdict.POSSIBLE_CAPTURE, "IPN " + verdict.name());
                    return rsp("99", "Outcome not final");
                }
                return rsp("02", "Order already confirmed");
            }
        }
    }

    // ---- buyer return trip --------------------------------------------------------------

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public PaymentRequest sync(String txnRef, String requesterEmail) {
        PaymentRequest p = transactions.execute(status -> {
            PaymentRequest payment = repository.findByTxnRef(txnRef).orElseThrow(() -> new PaymentNotFoundException(txnRef));
            reservations.assertOwnedBy(payment.getReservationId(), requesterEmail);
            return payment;
        });
        ProviderTransaction answer = null;
        if (p.getStatus() == PaymentStatus.PENDING || canCheckClosedPayment(p, clock.instant())) {
            try {
                answer = provider.query(p);
            } catch (RuntimeException e) {
                // Provider unreachable: report the still-pending state; the buyer polls, IPN/job settle it.
                log.warn("Sync of {} could not reach the provider: {}", txnRef, e.getMessage());
            }
        }
        ProviderTransaction result = answer;
        return transactions.execute(status -> {
            if (result != null) {
                if (resolveByQuery(p.getPaymentRequestId(), result) == Observation.UNRESOLVED) {
                    repository.markUnresolved(p.getPaymentRequestId(), clock.instant(), clock.instant().plus(Duration.ofMinutes(1)));
                }
            }
            return repository.findByTxnRef(txnRef).orElse(p);
        });
    }

    @Override
    @Transactional(readOnly = true)
    public PaymentRequest getByReservation(UUID reservationId, String requesterEmail) {
        reservations.assertOwnedBy(reservationId, requesterEmail);
        return repository.findByReservationId(reservationId).orElseThrow(() -> new PaymentNotFoundException(reservationId.toString()));
    }

    // ---- admin refund -------------------------------------------------------------------

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public PaymentRequest refund(UUID paymentRequestId, String requestedBy, String reason) {
        return refunds.refund(paymentRequestId, requestedBy, reason);
    }

    // ---- durable reconciliation ---------------------------------------------------------

    /**
     * Claims due payments in one short transaction (SKIP LOCKED; claims of crashed workers expire and are re-claimed), then queries the
     * provider with no database lock or transaction open, then applies each answer in its own transaction after re-reading the
     * payment. A failure of one item never affects the others.
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void reconcile() {
        Instant now = clock.instant();
        List<PaymentRequest> claimed = transactions.execute(status ->
                repository.claimDueReconciliations(now, claimBatch, workerId, now.plus(ReconciliationSchedule.CLAIM_TTL)));
        if (claimed != null) {
            for (PaymentRequest p : claimed) {
                reconcileClaimed(p);
            }
        }
        refunds.reconcile();
    }

    private void reconcileClaimed(PaymentRequest claimed) {
        Observation observation = Observation.WAITING;
        String outcome;
        try {
            Instant now = clock.instant();
            if (claimed.getStatus() == PaymentStatus.FAILED && claimed.getCompletedAt() != null
                    && Duration.between(claimed.getCompletedAt(), now).compareTo(FAILED_WATCH) >= 0) {
                finishClaim(claimed, "WATCH_ENDED", Observation.WAITING, true);
                return;
            }
            ProviderTransaction tx = provider.query(claimed); // no lock, no transaction
            outcome = tx.state().name();
            observation = transactions.execute(status -> resolveByQuery(claimed.getPaymentRequestId(), tx));
        } catch (RuntimeException e) {
            log.warn("Reconciliation of payment {} failed; will retry", claimed.getTxnRef(), e);
            outcome = "ERROR";
        }
        finishClaim(claimed, outcome, observation == null ? Observation.WAITING : observation, false);
    }

    private void finishClaim(PaymentRequest claimed, String outcome, Observation observation, boolean endWatch) {
        transactions.executeWithoutResult(status -> {
            Instant now = clock.instant();
            PaymentRequest current = repository.findByPaymentRequestId(claimed.getPaymentRequestId()).orElse(claimed);
            Instant reference = current.getStatus() == PaymentStatus.FAILED && current.getCompletedAt() != null
                    ? current.getCompletedAt() : current.getCreatedAt();
            boolean unresolved = observation == Observation.UNRESOLVED;
            String newState = endWatch ? "RESOLVED" : unresolved || current.getUnresolvedSince() != null ? "UNRESOLVED" : "SCHEDULED";
            Instant next = endWatch ? null : ReconciliationSchedule.nextQueryAt(now, reference, followUp);
            repository.recordQueryOutcome(claimed.getPaymentRequestId(), workerId, now, outcome, newState, next, unresolved);
            alertIfUnresolvedTooLong(repository.findByPaymentRequestId(claimed.getPaymentRequestId()).orElse(current), now);
        });
    }

    private void alertIfUnresolvedTooLong(PaymentRequest p, Instant now) {
        if (p.getUnresolvedSince() != null && p.getStatus() == PaymentStatus.PENDING
                && Duration.between(p.getUnresolvedSince(), now).compareTo(ReconciliationSchedule.ALERT_AFTER) >= 0) {
            cases.open(new FinancialCasePort.CaseDraft(p.getPaymentRequestId(), p.getReservationId(), FinancialCasePort.UNRESOLVED_COLLECTION,
                    "-", "HIGH", p.getProviderEnvironment(),
                    "Collection could not be determined after 5 minutes; the hold stays protected until the provider gives verified evidence"));
        }
    }

    private boolean canCheckClosedPayment(PaymentRequest payment, Instant now) {
        return payment.getStatus() == PaymentStatus.FAILED && payment.getCompletedAt() != null
                && !payment.getCompletedAt().isBefore(now.minus(FAILED_WATCH));
    }

    // ---- internals ----------------------------------------------------------------------

    private enum Observation { SETTLED, WAITING, UNRESOLVED }

    /**
     * Applies one provider answer. Re-reads the payment first, so a result that raced an IPN or a refund is judged against the
     * current state; the conditional UPDATE in {@link #settle} remains the arbiter. Never settles FAILED on absence, timeout,
     * expiry or an ambiguous status.
     */
    private Observation resolveByQuery(UUID paymentRequestId, ProviderTransaction tx) {
        PaymentRequest p = repository.findByPaymentRequestId(paymentRequestId).orElse(null);
        if (p == null) {
            return Observation.WAITING;
        }
        events.record(new ProviderEventPort.ProviderEvent(p.getPaymentRequestId(), "OUTBOUND_QUERY", tx.state().name(), tx.responseCode(),
                tx.transactionStatus(), tx.providerTxnNo(), "01", tx.state() == TransactionState.NOT_FOUND ? null : tx.amountCents(),
                true, true, String.valueOf(clock.instant().toEpochMilli())));
        boolean open = p.getStatus() == PaymentStatus.PENDING || p.getStatus() == PaymentStatus.FAILED;
        Instant now = clock.instant();
        switch (tx.state()) {
            case SUCCESS -> {
                if (!open) {
                    return Observation.WAITING;
                }
                if (tx.amountCents() != p.getAmountCents()) {
                    log.error("Query amount mismatch for {}: expected {} got {}", p.getTxnRef(), p.getAmountCents(), tx.amountCents());
                    openAmountMismatch(p, tx.providerTxnNo());
                    return Observation.UNRESOLVED;
                }
                return settle(p, true, tx.providerTxnNo(), tx.payDate(), null) ? Observation.SETTLED : Observation.WAITING;
            }
            case FAILED -> {
                if (p.getStatus() != PaymentStatus.PENDING) {
                    return Observation.WAITING; // a late lookup only identifies a confirmed charge
                }
                return settle(p, false, tx.providerTxnNo(), tx.payDate(), "provider: " + tx.message()) ? Observation.SETTLED : Observation.WAITING;
            }
            case POSSIBLE_CAPTURE -> {
                if (open) {
                    openPossibleCapture(p, "provider status " + tx.transactionStatus());
                    return Observation.UNRESOLVED;
                }
                return Observation.WAITING;
            }
            case AMBIGUOUS -> {
                return open ? Observation.UNRESOLVED : Observation.WAITING;
            }
            default -> { // PENDING / NOT_FOUND: only meaningful once the payment window is over, and even then never a failure
                boolean pastDeadline = p.getPayExpiresAt() != null && !p.getPayExpiresAt().isAfter(now);
                return p.getStatus() == PaymentStatus.PENDING && pastDeadline ? Observation.UNRESOLVED : Observation.WAITING;
            }
        }
    }

    private void observeUnresolved(PaymentRequest p, boolean possibleCapture, String why) {
        Instant now = clock.instant();
        // Lock order: the payment row (L5) is written before any financial-case row, exactly as settle() does.
        repository.markUnresolved(p.getPaymentRequestId(), now, now.plus(Duration.ofMinutes(1)));
        if (possibleCapture) {
            openPossibleCapture(p, why);
        }
        alertIfUnresolvedTooLong(repository.findByPaymentRequestId(p.getPaymentRequestId()).orElse(p), now);
    }

    private void openPossibleCapture(PaymentRequest p, String why) {
        cases.open(new FinancialCasePort.CaseDraft(p.getPaymentRequestId(), p.getReservationId(), FinancialCasePort.POSSIBLE_CAPTURE_AMBIGUOUS,
                "-", "HIGH", p.getProviderEnvironment(), "Money may have been debited (" + why + "); the payment is protected until verified"));
    }

    private void openAmountMismatch(PaymentRequest p, String providerTxnNo) {
        // payment row (L5) first, then the case (see observeUnresolved)
        repository.markUnresolved(p.getPaymentRequestId(), clock.instant(), clock.instant().plus(Duration.ofMinutes(1)));
        cases.open(new FinancialCasePort.CaseDraft(p.getPaymentRequestId(), p.getReservationId(), FinancialCasePort.AMOUNT_MISMATCH_CAPTURED,
                providerTxnNo == null ? "-" : providerTxnNo, "HIGH", p.getProviderEnvironment(),
                "Provider reports a verified result with an amount different from the stored payment; ADMIN review required"));
    }

    private boolean settle(PaymentRequest p, boolean success, String providerTxnNo, String payDate, String failureReason) {
        reservations.lockReservation(p.getReservationId());
        Instant now = clock.instant();
        PaymentRequest transition = copyOf(p);
        transition.setCompletedAt(now);
        transition.setProviderTxnNo(providerTxnNo);
        transition.setProviderPaidAt(payDate);
        if (p.getStatus() == PaymentStatus.FAILED) {
            return success && recordLateCharge(p, transition);
        }

        if (success && reservations.isStillHeld(p.getReservationId())) {
            transition.setStatus(PaymentStatus.COMPLETED);
            transition.setReconciliationState("RESOLVED");
        } else if (success) {
            // Paid, but the reservation is gone (cancelled meanwhile): never keep money for nothing.
            transition.setStatus(PaymentStatus.REFUND_REQUIRED);
            transition.setFailureReason("paid but reservation no longer held");
            transition.setReconciliationState("RESOLVED");
        } else {
            transition.setStatus(PaymentStatus.FAILED);
            transition.setFailureReason(failureReason);
            // keep watching for a late capture after a definitive failure
            transition.setReconciliationState("SCHEDULED");
            transition.setNextQueryAt(now.plus(FAILED_FIRST_RECHECK));
        }

        // A conditional database update is the arbiter when IPN, sync, and reconciliation race.
        // Publish only after this call wins; the surrounding transaction keeps the update and
        // outbox record atomic. Persistence/outbox exceptions intentionally propagate to the caller.
        if (!repository.saveIfPending(transition)) {
            return success && recordLateCharge(p, transition);
        }
        copySettlementFields(transition, p);
        if (p.getStatus() == PaymentStatus.COMPLETED) {
            outbox.publish(p.getPaymentRequestId().toString(), "payment-completed", "payment-completed",
                    new PaymentCompletedEvent(UUID.randomUUID(), p.getPaymentRequestId(), p.getReservationId()));
            cases.closeOpen(p.getPaymentRequestId(), List.of(FinancialCasePort.UNRESOLVED_COLLECTION, FinancialCasePort.POSSIBLE_CAPTURE_AMBIGUOUS), "PROVIDER_CONFIRMED");
        } else if (success) {
            log.error("Payment {} succeeded but reservation {} is not held - refund required", p.getTxnRef(), p.getReservationId());
            openRefundObligation(p, "Paid but the reservation was no longer held");
            cases.closeOpen(p.getPaymentRequestId(), List.of(FinancialCasePort.UNRESOLVED_COLLECTION, FinancialCasePort.POSSIBLE_CAPTURE_AMBIGUOUS), "PROVIDER_CONFIRMED");
        } else {
            outbox.publish(p.getPaymentRequestId().toString(), "payment-failed", "payment-failed",
                    new PaymentFailedEvent(UUID.randomUUID(), p.getPaymentRequestId(), p.getReservationId(),
                            failureReason == null ? "declined" : failureReason));
            cases.closeOpen(p.getPaymentRequestId(), List.of(FinancialCasePort.UNRESOLVED_COLLECTION, FinancialCasePort.POSSIBLE_CAPTURE_AMBIGUOUS), "PROVIDER_RESOLVED_NO_CAPTURE");
        }
        log.info("Payment {} settled -> {}", p.getTxnRef(), p.getStatus());
        return true;
    }

    private boolean recordLateCharge(PaymentRequest payment, PaymentRequest transition) {
        transition.setStatus(PaymentStatus.REFUND_REQUIRED);
        // The failure may already have released the reservation. Never reopen a failed checkout.
        transition.setFailureReason("payment confirmed after checkout was closed");
        transition.setReconciliationState("RESOLVED");
        transition.setNextQueryAt(null);
        if (!repository.saveIfFailed(transition)) {
            return false;
        }
        copySettlementFields(transition, payment);
        openRefundObligation(payment, "Verified capture after the checkout was closed");
        cases.closeOpen(payment.getPaymentRequestId(), List.of(FinancialCasePort.UNRESOLVED_COLLECTION, FinancialCasePort.POSSIBLE_CAPTURE_AMBIGUOUS), "PROVIDER_CONFIRMED");
        log.warn("Late charge for payment {} requires a refund", payment.getTxnRef());
        return true;
    }

    private void openRefundObligation(PaymentRequest p, String summary) {
        cases.open(new FinancialCasePort.CaseDraft(p.getPaymentRequestId(), p.getReservationId(), FinancialCasePort.REFUND_REQUIRED_OBLIGATION,
                "-", "HIGH", p.getProviderEnvironment(), summary));
    }

    private static PaymentRequest copyOf(PaymentRequest p) {
        return PaymentRequest.builder()
                .id(p.getId())
                .paymentRequestId(p.getPaymentRequestId())
                .reservationId(p.getReservationId())
                .amountCents(p.getAmountCents())
                .status(p.getStatus())
                .createdAt(p.getCreatedAt())
                .completedAt(p.getCompletedAt())
                .provider(p.getProvider())
                .txnRef(p.getTxnRef())
                .providerTxnNo(p.getProviderTxnNo())
                .providerCreatedAt(p.getProviderCreatedAt())
                .providerPaidAt(p.getProviderPaidAt())
                .payExpiresAt(p.getPayExpiresAt())
                .failureReason(p.getFailureReason())
                .refundedAt(p.getRefundedAt())
                .providerEnvironment(p.getProviderEnvironment())
                .paymentUrl(p.getPaymentUrl())
                .build();
    }

    private static void copySettlementFields(PaymentRequest source, PaymentRequest target) {
        target.setStatus(source.getStatus());
        target.setCompletedAt(source.getCompletedAt());
        target.setProviderTxnNo(source.getProviderTxnNo());
        target.setProviderPaidAt(source.getProviderPaidAt());
        target.setFailureReason(source.getFailureReason());
        target.setReconciliationState(source.getReconciliationState());
        target.setNextQueryAt(source.getNextQueryAt());
    }

    private static Map<String, String> rsp(String code, String message) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("RspCode", code);
        m.put("Message", message);
        return m;
    }
}
