package com.ticketing.payment.application.service;

import com.ticketing.catalog.application.port.RefundFacts;
import com.ticketing.catalog.application.port.RefundReservationUseCase;
import com.ticketing.payment.application.port.FinancialCasePort;
import com.ticketing.payment.application.port.OnlinePaymentPort;
import com.ticketing.payment.application.port.OnlinePaymentPort.RefundResult;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.application.port.ProviderEventPort;
import com.ticketing.payment.application.port.ReservationPricingPort;
import com.ticketing.payment.domain.event.PaymentRefundedEvent;
import com.ticketing.payment.domain.exception.PaymentNotFoundException;
import com.ticketing.payment.domain.exception.PaymentNotRefundableException;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.shared.application.IdBatchCursor;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import com.ticketing.shared.application.port.TicketUsagePort;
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
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Refund claims and execution (D-06). Order of every refund: validate eligibility and write a durable claim (L2 -> L5 -> L6 per
 * ticket, one transaction) -> mark SUBMITTING (the exactly-once gate) -> provider call with no lock and no transaction -> apply the
 * verified outcome (L2 -> L5). An ambiguous outcome is only ever looked up, never re-submitted; a definitive rejection releases
 * the claim and needs a fresh ADMIN request, which gets a new request id.
 */
@Service
@Slf4j
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression(com.ticketing.payment.application.service.PaymentCapabilities.VNPAY_ENABLED_EXPRESSION)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class PaymentRefundApplicationService {

    public static final int MAX_REASON_LENGTH = 500;
    private static final int MAX_REFUND_LOOKUPS = 12;
    private static final long REFUND_SUBMISSION_GRACE_SECONDS = 20;
    private static final Duration VOLUNTARY_CUTOFF = Duration.ofHours(24);

    private final PaymentRequestRepositoryPort repository;
    private final OnlinePaymentPort provider;
    private final ReservationPricingPort reservations;
    private final RefundReservationUseCase catalog;
    private final OutboxEventPublisherPort outbox;
    private final TransactionOperations transactions;
    private final TicketUsagePort ticketUsage;
    private final FinancialCasePort cases;
    private final ProviderEventPort events;
    private final Clock clock;
    private final com.ticketing.shared.application.port.AuditPort audit;
    private final boolean autoSubmitUnfulfilled;
    private final boolean refundSubmissionEnabled;
    private final IdBatchCursor lookupCursor = new IdBatchCursor(MAX_REFUND_LOOKUPS);
    private final IdBatchCursor submissionCursor = new IdBatchCursor(2);

    public PaymentRefundApplicationService(PaymentRequestRepositoryPort repository, OnlinePaymentPort provider,
                                           ReservationPricingPort reservations, RefundReservationUseCase catalog,
                                           OutboxEventPublisherPort outbox, TransactionOperations transactions,
                                           TicketUsagePort ticketUsage, FinancialCasePort cases, ProviderEventPort events, Clock clock,
                                           com.ticketing.shared.application.port.AuditPort audit,
                                           @Value("${ticketing.payment.refund.auto-submit-unfulfilled:false}") boolean autoSubmitUnfulfilled,
                                           @Value("${ticketing.payment.vnpay.refund-enabled:false}") boolean refundSubmissionEnabled) {
        this.repository = repository;
        this.provider = provider;
        this.reservations = reservations;
        this.catalog = catalog;
        this.outbox = outbox;
        this.transactions = transactions;
        this.ticketUsage = ticketUsage;
        this.cases = cases;
        this.events = events;
        this.clock = clock;
        this.audit = audit;
        this.autoSubmitUnfulfilled = autoSubmitUnfulfilled;
        this.refundSubmissionEnabled = refundSubmissionEnabled;
        log.info("VNPay refund command submission enabled={} (autoSubmitUnfulfilled={})", refundSubmissionEnabled, autoSubmitUnfulfilled);
    }

    /** Trimmed, non-blank, at most {@value #MAX_REASON_LENGTH} characters; no default reason is ever invented. */
    public static String normalizeReason(String reason) {
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new com.ticketing.payment.domain.exception.InvalidPaymentInputException("A refund reason is required");
        }
        if (trimmed.length() > MAX_REASON_LENGTH) {
            throw new com.ticketing.payment.domain.exception.InvalidPaymentInputException("The refund reason must be at most " + MAX_REASON_LENGTH + " characters");
        }
        return trimmed;
    }

    public PaymentRequest refund(UUID paymentRequestId, String requestedBy, String reason) {
        RefundWork claimed;
        PaymentRequest payment;
        try {
            String normalized = normalizeReason(reason);
            if (!refundSubmissionEnabled) { // no provider refund command (manual, retried or recovered) unless explicitly enabled
                throw new PaymentNotRefundableException("Provider refund submission is disabled in this environment");
            }
            payment = find(paymentRequestId);
            PaymentRequest toClaim = payment;
            claimed = transactions.execute(status -> claim(toClaim, requestedBy, normalized));
        } catch (PaymentNotRefundableException | com.ticketing.payment.domain.exception.InvalidPaymentInputException refused) {
            auditRefundRefusal(paymentRequestId, refused);
            throw refused;
        }
        // The claim is committed before anything else happens; SUBMITTING is a second small transaction and the exactly-once gate.
        RefundWork work = claimed.fresh() ? new RefundWork(claimed.payment(), submitGate(claimed.payment()), true) : claimed;
        PaymentRequest current = work.submit()
                || (work.payment().getRefundRequestedAt() != null
                    && work.payment().getRefundRequestedAt().isBefore(clock.instant().minusSeconds(REFUND_SUBMISSION_GRACE_SECONDS)))
                ? process(work, requestedBy) : work.payment();
        if (current.getStatus() == PaymentStatus.REFUNDED) {
            return current;
        }
        throw new PaymentNotRefundableException(current.isRefundRejected()
                ? "VNPay refused the refund" : "VNPay refund is awaiting confirmation");
    }

    /** AE-PAY-002 DENIED: the refund was refused before any claim existed. Runs here because refund() has no transaction; never hides the refusal. */
    private void auditRefundRefusal(UUID paymentRequestId, RuntimeException refused) {
        try {
            String code = refused instanceof PaymentNotRefundableException && !refundSubmissionEnabled ? "REFUND_SUBMISSION_DISABLED"
                    : refused instanceof PaymentNotRefundableException ? "REFUND_NOT_ELIGIBLE" : "INVALID_REFUND_INPUT";
            audit.recordDurably(com.ticketing.shared.domain.AuditFact.of("PAYMENT_REFUND_REQUESTED", "DENIED", audit.currentActor(), "PAYMENT", paymentRequestId)
                    .reason(code).build());
        } catch (RuntimeException auditFailure) {
            log.error("Could not record the refund refusal audit event for payment {}: {}", paymentRequestId, auditFailure.getClass().getSimpleName());
        }
    }

    public void reconcile() {
        Instant startedBefore = clock.instant().minusSeconds(REFUND_SUBMISSION_GRACE_SECONDS);
        var lookups = lookupCursor.next(repository::latestPaymentId,
                (after, through, limit) -> repository.findUnconfirmedRefunds(startedBefore, after, through, limit),
                PaymentRequest::getId);
        for (PaymentRequest payment : lookups) {
            try {
                if (!refundSubmissionEnabled && "CLAIMED".equals(payment.getRefundState())) {
                    continue; // an unsent claim is never submitted while refund submission is disabled; lookups of sent ones stay read-only
                }
                // A claim that crashed before SUBMITTING may be sent once; anything already submitted is only looked up.
                boolean submit = "CLAIMED".equals(payment.getRefundState())
                        && Boolean.TRUE.equals(transactions.execute(s -> repository.markRefundSubmitting(payment.getPaymentRequestId(), clock.instant())));
                process(new RefundWork(payment, submit, false), payment.getRefundRequestedBy() == null ? "system" : payment.getRefundRequestedBy());
            } catch (RuntimeException e) {
                log.warn("Could not reconcile refund for payment {}", payment.getPaymentRequestId(), e);
            }
        }
        if (!autoSubmitUnfulfilled || !refundSubmissionEnabled) {
            return; // PD-03 / F-19: no automatic provider refund commands unless explicitly enabled
        }
        var submissions = submissionCursor.next(repository::latestPaymentId, repository::findPaymentsAwaitingRefund, PaymentRequest::getId);
        for (PaymentRequest payment : submissions) {
            try {
                RefundWork claimed = transactions.execute(status -> claim(payment, "system", "automatic refund of a captured, unfulfilled payment"));
                if (claimed.fresh() && submitGate(claimed.payment())) {
                    process(new RefundWork(claimed.payment(), true, true), "system");
                }
            } catch (RuntimeException e) {
                log.warn("Could not prepare refund for payment {}", payment.getPaymentRequestId(), e);
            }
        }
    }

    /** tx1: eligibility and the durable claim, L2 -> L5 -> L6 (per ticket, id order). Returns null when the payment is not refundable at all. */
    private RefundWork claim(PaymentRequest payment, String requestedBy, String reason) {
        reservations.lockReservationForUsageDecision(payment.getReservationId());          // G shared + L1 shared, then L2 (D-B08-18)
        PaymentRequest current = findForUpdate(payment.getPaymentRequestId());             // L5
        if (current.getRefundRequestId() != null && !current.isRefundRejected()) {
            return new RefundWork(current, false, false);                                   // idempotent: an active or confirmed claim exists
        }
        RefundFacts facts = reservations.refundFacts(current.getReservationId());
        String kind = eligibleKind(current, facts, clock.instant());
        List<RefundFacts.TicketFact> issued = facts.tickets().stream().filter(t -> "ISSUED".equals(t.status()))
                .sorted(Comparator.comparing(t -> t.ticketId().toString())).toList();
        if ("VOLUNTARY".equals(kind) && !ticketUsage.usageEstablishable(issued.stream().map(RefundFacts.TicketFact::ticketId).toList())) {
            throw new PaymentNotRefundableException("Offline gate admission may still be in progress for this event; "
                    + "ticket usage cannot be established safely, so the refund is refused for now");
        }
        for (var ticket : issued) {                                                         // L6
            boolean held = "EVENT_CANCELLATION".equals(kind)
                    ? holdUnconditionally(ticket.ticketId())
                    : ticketUsage.voidIfUnused(ticket.ticketId(), TicketUsagePort.REFUND_HOLD_REASON);
            if (!held) {
                throw new PaymentNotRefundableException("A ticket of this order was already used to enter; it cannot be refunded");
            }
        }
        boolean resubmission = current.isRefundRejected();
        current.setRefundRequestId(UUID.randomUUID());
        current.setRefundRequestedAt(clock.instant());
        current.setRefundRejected(false);
        current.setRefundState("CLAIMED");
        current.setRefundKind(kind);
        current.setRefundReason(reason);
        current.setRefundRequestedBy(requestedBy);
        current.setRefundSubmitStartedAt(null);
        PaymentRequest saved = repository.save(current);
        if (resubmission) {
            cases.findForPayment(saved.getPaymentRequestId()).stream()
                    .filter(c -> FinancialCasePort.REFUND_REJECTED.equals(c.caseType()) && !"CLOSED".equals(c.state()))
                    .forEach(c -> cases.disposition(c.caseId(), "AUTHORIZE_REFUND_RESUBMISSION", "ACTION_RECORDED", null, requestedBy,
                            reason, "ADMIN_REQUEST", saved.getRefundRequestId().toString()));
        }
        // AE-PAY-002: same transaction as the durable claim, last statement (after L2 -> L5 -> L6). The free-text reason is not copied.
        audit.record(com.ticketing.shared.domain.AuditFact.success("PAYMENT_REFUND_REQUESTED", audit.currentActor(), "PAYMENT", saved.getPaymentRequestId())
                .after("refund_state", "CLAIMED", "refund_kind", kind)
                .metadata("reservation_id", saved.getReservationId(), "refund_request_id", saved.getRefundRequestId()).build());
        return new RefundWork(saved, false, true);
    }

    private boolean submitGate(PaymentRequest claimed) {
        return Boolean.TRUE.equals(transactions.execute(s -> repository.markRefundSubmitting(claimed.getPaymentRequestId(), clock.instant())));
    }

    private boolean holdUnconditionally(UUID ticketId) {
        ticketUsage.voidTicket(ticketId, TicketUsagePort.REFUND_HOLD_REASON, clock.instant());
        return true;
    }

    private String eligibleKind(PaymentRequest p, RefundFacts facts, Instant now) {
        if (!"VNPAY".equals(p.getProvider())) {
            throw new PaymentNotRefundableException("Only a VNPAY payment can be refunded; MOCK and FREE payments have no provider capture");
        }
        if (p.getProviderTxnNo() == null || p.getProviderTxnNo().isBlank() || p.getProviderPaidAt() == null) {
            throw new PaymentNotRefundableException("The capture has not been verified yet; it cannot be refunded");
        }
        if (p.getStatus() == PaymentStatus.REFUND_REQUIRED) {
            return "CAPTURED_UNFULFILLED";
        }
        if (p.getStatus() != PaymentStatus.COMPLETED) {
            throw new PaymentNotRefundableException("Only a COMPLETED or REFUND_REQUIRED VNPAY payment can be refunded");
        }
        if (facts.eventCancelled()) {
            return "EVENT_CANCELLATION";
        }
        if (facts.eventStartsAt() != null && now.isAfter(facts.eventStartsAt().minus(VOLUNTARY_CUTOFF))) {
            throw new PaymentNotRefundableException("Voluntary refunds close 24 hours before the event starts");
        }
        // DEC-B06-05: every ticket of the order shares its reservation, so a TRANSFERRED row anywhere in the order means some lineage
        // changed hands. The payer is not necessarily the holder and a partial refund is not supported: no voluntary full refund.
        // (Event cancellation and captured-but-unfulfilled obligations return above, before this rule.)
        if (facts.tickets().stream().anyMatch(t -> "TRANSFERRED".equals(t.status()))) {
            throw new PaymentNotRefundableException("A ticket of this order was transferred to another account; a voluntary refund of the payment is not permitted");
        }
        boolean anyIssued = facts.tickets().stream().anyMatch(t -> "ISSUED".equals(t.status()));
        boolean allRefundable = facts.tickets().stream().allMatch(t -> "ISSUED".equals(t.status()));
        if (!anyIssued || !allRefundable) {
            throw new PaymentNotRefundableException("The order's tickets are not in a refundable state");
        }
        return "VOLUNTARY";
    }

    private PaymentRequest process(RefundWork work, String requestedBy) {
        PaymentRequest payment = work.payment();
        RefundResult result;
        try {
            result = work.submit() ? provider.refund(payment, requestedBy) : provider.lookupRefund(payment);
        } catch (RuntimeException e) {
            log.warn("Refund {} is awaiting provider confirmation for payment {}: {}",
                    payment.getRefundRequestId(), payment.getPaymentRequestId(), e.getMessage());
            transactions.executeWithoutResult(s -> markUnconfirmed(payment, "ERROR"));
            return find(payment.getPaymentRequestId());
        }
        events.record(new ProviderEventPort.ProviderEvent(payment.getPaymentRequestId(),
                work.submit() ? "OUTBOUND_REFUND" : "OUTBOUND_REFUND_QUERY",
                result.accepted() ? "CONFIRMED" : result.rejected() ? "REJECTED" : "UNCONFIRMED", null, null, null, "02",
                payment.getAmountCents(), true, true, payment.getRefundRequestId() + ":" + clock.instant().toEpochMilli()));
        if (result.accepted() || result.rejected()) {
            return transactions.execute(status -> applyOutcome(payment, result));
        }
        transactions.executeWithoutResult(s -> markUnconfirmed(payment, "UNKNOWN"));
        return find(payment.getPaymentRequestId());
    }

    private void markUnconfirmed(PaymentRequest attempt, String code) {
        reservations.lockReservation(attempt.getReservationId());
        PaymentRequest payment = findForUpdate(attempt.getPaymentRequestId());
        if (!attempt.getRefundRequestId().equals(payment.getRefundRequestId()) || payment.getStatus() == PaymentStatus.REFUNDED
                || payment.isRefundRejected()) {
            return;
        }
        payment.setRefundState("UNCONFIRMED");
        payment.setRefundLastAttemptAt(clock.instant());
        payment.setRefundLastResponseCode(code);
        repository.save(payment);
        cases.open(new FinancialCasePort.CaseDraft(payment.getPaymentRequestId(), payment.getReservationId(),
                FinancialCasePort.REFUND_UNCONFIRMED, payment.getRefundRequestId().toString(), "HIGH", payment.getProviderEnvironment(),
                "The provider refund outcome is not confirmed; lookup only, no new refund command is sent automatically"));
    }

    private PaymentRequest applyOutcome(PaymentRequest attempt, RefundResult result) {
        reservations.lockReservation(attempt.getReservationId());
        PaymentRequest payment = findForUpdate(attempt.getPaymentRequestId());
        if (!attempt.getRefundRequestId().equals(payment.getRefundRequestId())
                || payment.getStatus() == PaymentStatus.REFUNDED) {
            return payment;
        }
        if (result.rejected()) {
            payment.setRefundRejected(true);
            payment.setRefundState("REJECTED");
            payment.setRefundLastAttemptAt(clock.instant());
            PaymentRequest saved = repository.save(payment);
            reservations.refundFacts(saved.getReservationId()).tickets().stream().filter(t -> "ISSUED".equals(t.status()))
                    .sorted(Comparator.comparing(t -> t.ticketId().toString()))
                    .forEach(t -> ticketUsage.releaseRefundHold(t.ticketId()));                // claim released for scan/transfer
            cases.open(new FinancialCasePort.CaseDraft(saved.getPaymentRequestId(), saved.getReservationId(), FinancialCasePort.REFUND_REJECTED,
                    saved.getRefundRequestId().toString(), "HIGH", saved.getProviderEnvironment(),
                    "The provider definitively rejected the refund; a new ADMIN-authorized request is required"));
            cases.closeOpen(saved.getPaymentRequestId(), List.of(FinancialCasePort.REFUND_UNCONFIRMED), "SUPERSEDED_BY_SYSTEM");
            log.warn("VNPay refused refund {} for payment {}: {}", saved.getRefundRequestId(), saved.getPaymentRequestId(), result.message());
            return saved;
        }

        boolean adminRefund = payment.getStatus() == PaymentStatus.COMPLETED;
        payment.setStatus(PaymentStatus.REFUNDED);
        payment.setRefundedAt(clock.instant());
        payment.setRefundRejected(false);
        payment.setRefundState("CONFIRMED");
        PaymentRequest saved = repository.save(payment);
        catalog.refundReservation(saved.getReservationId());
        if (adminRefund) {
            outbox.publish(saved.getPaymentRequestId().toString(), "payment-refunded", "payment-refunded",
                    new PaymentRefundedEvent(UUID.randomUUID(), saved.getPaymentRequestId(), saved.getReservationId()));
        }
        cases.closeOpen(saved.getPaymentRequestId(), List.of(FinancialCasePort.REFUND_REQUIRED_OBLIGATION, FinancialCasePort.REFUND_REJECTED,
                FinancialCasePort.REFUND_UNCONFIRMED, FinancialCasePort.CAPTURE_ON_CANCELLED_EVENT_ISSUED), "PROVIDER_CONFIRMED");
        log.info("Refund {} confirmed for payment {}", saved.getRefundRequestId(), saved.getPaymentRequestId());
        return saved;
    }

    private PaymentRequest find(UUID paymentRequestId) {
        return repository.findByPaymentRequestId(paymentRequestId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentRequestId.toString()));
    }

    private PaymentRequest findForUpdate(UUID paymentRequestId) {
        return repository.findByPaymentRequestIdForUpdate(paymentRequestId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentRequestId.toString()));
    }

    private record RefundWork(PaymentRequest payment, boolean submit, boolean fresh) {
    }
}
