package com.ticketing.payment.infrastructure.persistence;

import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class PaymentRequestRepositoryAdapter implements PaymentRequestRepositoryPort {

    private final SpringDataPaymentRequestJpaRepository jpaRepository;

    @Override
    public PaymentRequest save(PaymentRequest paymentRequest) {
        return toDomain(jpaRepository.save(toEntity(paymentRequest)));
    }

    @Override
    public boolean markRefundRequiredIfCaptured(UUID reservationId, String reason) {
        return jpaRepository.markRefundRequiredIfCaptured(reservationId, reason) == 1;
    }

    @Override
    public boolean saveIfPending(PaymentRequest paymentRequest) {
        return updateSettlement(paymentRequest, PaymentStatus.PENDING);
    }

    @Override
    public boolean saveIfFailed(PaymentRequest paymentRequest) {
        return updateSettlement(paymentRequest, PaymentStatus.FAILED);
    }

    private boolean updateSettlement(PaymentRequest paymentRequest, PaymentStatus expectedStatus) {
        return jpaRepository.updateSettlement(paymentRequest.getPaymentRequestId(), expectedStatus.name(), paymentRequest.getStatus().name(),
                paymentRequest.getCompletedAt(), paymentRequest.getProviderTxnNo(), paymentRequest.getProviderPaidAt(),
                paymentRequest.getFailureReason(), paymentRequest.getReconciliationState(), paymentRequest.getNextQueryAt()) == 1;
    }

    @Override
    public Optional<PaymentRequest> findByTxnRef(String txnRef) {
        return jpaRepository.findByTxnRef(txnRef).map(PaymentRequestRepositoryAdapter::toDomain);
    }

    @Override
    public Optional<PaymentRequest> findByPaymentRequestId(UUID paymentRequestId) {
        return jpaRepository.findByPaymentRequestId(paymentRequestId).map(PaymentRequestRepositoryAdapter::toDomain);
    }

    @Override
    public Optional<PaymentRequest> findByPaymentRequestIdForUpdate(UUID paymentRequestId) {
        return jpaRepository.findByPaymentRequestIdForUpdate(paymentRequestId).map(PaymentRequestRepositoryAdapter::toDomain);
    }

    @Override
    public long latestPaymentId() {
        return jpaRepository.latestPaymentId();
    }

    @Override
    public List<PaymentRequest> findPendingPayments(Instant createdBefore, Instant expiresBefore, long afterId, long throughId, int limit) {
        return toDomain(jpaRepository.findPendingPayments(createdBefore, expiresBefore, afterId, throughId, PageRequest.ofSize(limit)));
    }

    @Override
    public List<PaymentRequest> findRecentFailedPayments(String failureReason, Instant since, long afterId, long throughId, int limit) {
        return toDomain(jpaRepository.findRecentFailedPayments(failureReason, since, afterId, throughId, PageRequest.ofSize(limit)));
    }

    @Override
    public List<PaymentRequest> findUnconfirmedRefunds(Instant startedBefore, long afterId, long throughId, int limit) {
        return toDomain(jpaRepository.findUnconfirmedRefunds(startedBefore, afterId, throughId, PageRequest.ofSize(limit)));
    }

    @Override
    public List<PaymentRequest> findPaymentsAwaitingRefund(long afterId, long throughId, int limit) {
        return toDomain(jpaRepository.findPaymentsAwaitingRefund(afterId, throughId, PageRequest.ofSize(limit)));
    }

    @Override
    public List<PaymentRequest> findPaidReservationsAwaitingIssuance(Instant completedBefore, long afterId, long throughId, int limit) {
        return toDomain(jpaRepository.findPaidReservationsAwaitingIssuance(completedBefore, afterId, throughId, limit));
    }

    @Override
    public List<PaymentRequest> findRefundedReservationsAwaitingRevocation(long afterId, long throughId, int limit) {
        return toDomain(jpaRepository.findRefundedReservationsAwaitingRevocation(afterId, throughId, limit));
    }

    @Override
    public Optional<PaymentStatus> findStatusByReservationId(UUID reservationId) {
        return jpaRepository.findStatusByReservationId(reservationId).map(PaymentStatus::valueOf);
    }

    @Override
    public Optional<PaymentRequest> findByReservationId(UUID reservationId) {
        return jpaRepository.findByReservationId(reservationId).map(PaymentRequestRepositoryAdapter::toDomain);
    }

    @Override
    public List<PaymentRequest> claimDueReconciliations(Instant now, int limit, String workerId, Instant claimExpiresAt) {
        List<PaymentRequestEntity> due = jpaRepository.lockDueForReconciliation(now, limit);
        due.forEach(e -> {
            e.setReconciliationState("CLAIMED");
            e.setClaimedBy(workerId);
            e.setClaimExpiresAt(claimExpiresAt);
        });
        jpaRepository.saveAll(due);
        return toDomain(due);
    }

    @Override
    public boolean recordQueryOutcome(UUID id, String workerId, Instant now, String outcome, String newState,
                                      Instant nextQueryAt, boolean markUnresolved) {
        return jpaRepository.recordQueryOutcome(id, workerId, now, outcome, newState, nextQueryAt, markUnresolved) == 1;
    }

    @Override
    public boolean markUnresolved(UUID id, Instant now, Instant nextQueryAt) {
        return jpaRepository.markUnresolved(id, now, nextQueryAt) == 1;
    }

    @Override
    public boolean markRefundSubmitting(UUID id, Instant now) {
        return jpaRepository.markRefundSubmitting(id, now) == 1;
    }

    @Override
    public boolean scheduleRecheck(UUID id, Instant now) {
        return jpaRepository.scheduleRecheck(id, now) == 1;
    }

    @Override
    public long countAbandonedClaims(Instant now) {
        return jpaRepository.countAbandonedClaims(now);
    }

    /** refund_state is kept consistent with the request id and the settled outcome (chk_pr_refund_state_request). */
    private static String refundStateOf(PaymentRequest p) {
        if (p.getRefundRequestId() == null) {
            return "NONE";
        }
        if (p.getStatus() == PaymentStatus.REFUNDED) {
            return "CONFIRMED";
        }
        if (p.isRefundRejected()) {
            return "REJECTED";
        }
        String state = p.getRefundState();
        return state == null || "NONE".equals(state) || "CONFIRMED".equals(state) || "REJECTED".equals(state) ? "UNCONFIRMED" : state;
    }

    private static String environmentOf(PaymentRequest p) {
        if (p.getProviderEnvironment() != null) {
            return p.getProviderEnvironment();
        }
        // Creation paths set the environment explicitly for VNPAY; MOCK and FREE are derived, never inferred from configuration.
        return switch (p.getProvider() == null ? "MOCK" : p.getProvider()) {
            case "FREE" -> "FREE";
            case "VNPAY" -> "UNKNOWN_LEGACY";
            default -> "MOCK_SIMULATED";
        };
    }

    private static List<PaymentRequest> toDomain(List<PaymentRequestEntity> payments) {
        return payments.stream().map(PaymentRequestRepositoryAdapter::toDomain).toList();
    }

    private static PaymentRequestEntity toEntity(PaymentRequest paymentRequest) {
        return PaymentRequestEntity.builder()
                .id(paymentRequest.getId())
                .paymentRequestId(paymentRequest.getPaymentRequestId())
                .reservationId(paymentRequest.getReservationId())
                .amountCents(paymentRequest.getAmountCents())
                .status(paymentRequest.getStatus().name())
                .createdAt(paymentRequest.getCreatedAt())
                .completedAt(paymentRequest.getCompletedAt())
                .provider(paymentRequest.getProvider() == null ? "MOCK" : paymentRequest.getProvider())
                .txnRef(paymentRequest.getTxnRef())
                .providerTxnNo(paymentRequest.getProviderTxnNo())
                .providerCreatedAt(paymentRequest.getProviderCreatedAt())
                .providerPaidAt(paymentRequest.getProviderPaidAt())
                .payExpiresAt(paymentRequest.getPayExpiresAt())
                .failureReason(paymentRequest.getFailureReason())
                .refundedAt(paymentRequest.getRefundedAt())
                .refundRequestId(paymentRequest.getRefundRequestId())
                .refundRequestedAt(paymentRequest.getRefundRequestedAt())
                .refundRejected(paymentRequest.isRefundRejected())
                .nextQueryAt(paymentRequest.getNextQueryAt())
                .lastQueryAt(paymentRequest.getLastQueryAt())
                .unresolvedSince(paymentRequest.getUnresolvedSince())
                .claimExpiresAt(paymentRequest.getClaimExpiresAt())
                .claimedBy(paymentRequest.getClaimedBy())
                .queryAttempts(paymentRequest.getQueryAttempts())
                .lastQueryOutcome(paymentRequest.getLastQueryOutcome())
                .refundKind(paymentRequest.getRefundKind())
                .refundReason(paymentRequest.getRefundReason())
                .refundRequestedBy(paymentRequest.getRefundRequestedBy())
                .refundSubmitStartedAt(paymentRequest.getRefundSubmitStartedAt())
                .refundLastAttemptAt(paymentRequest.getRefundLastAttemptAt())
                .refundLastResponseCode(paymentRequest.getRefundLastResponseCode())
                .providerEnvironment(environmentOf(paymentRequest))
                .reconciliationState(paymentRequest.getReconciliationState() == null ? "NOT_REQUIRED" : paymentRequest.getReconciliationState())
                .refundState(refundStateOf(paymentRequest))
                .build();
    }

    static PaymentRequest toDomainPublic(PaymentRequestEntity entity) {
        return toDomain(entity);
    }

    private static PaymentRequest toDomain(PaymentRequestEntity entity) {
        return PaymentRequest.builder()
                .id(entity.getId())
                .paymentRequestId(entity.getPaymentRequestId())
                .reservationId(entity.getReservationId())
                .amountCents(entity.getAmountCents())
                .status(PaymentStatus.valueOf(entity.getStatus()))
                .createdAt(entity.getCreatedAt())
                .completedAt(entity.getCompletedAt())
                .provider(entity.getProvider())
                .txnRef(entity.getTxnRef())
                .providerTxnNo(entity.getProviderTxnNo())
                .providerCreatedAt(entity.getProviderCreatedAt())
                .providerPaidAt(entity.getProviderPaidAt())
                .payExpiresAt(entity.getPayExpiresAt())
                .failureReason(entity.getFailureReason())
                .refundedAt(entity.getRefundedAt())
                .refundRequestId(entity.getRefundRequestId())
                .refundRequestedAt(entity.getRefundRequestedAt())
                .refundRejected(entity.isRefundRejected())
                .providerEnvironment(entity.getProviderEnvironment())
                .reconciliationState(entity.getReconciliationState())
                .nextQueryAt(entity.getNextQueryAt())
                .lastQueryAt(entity.getLastQueryAt())
                .unresolvedSince(entity.getUnresolvedSince())
                .claimExpiresAt(entity.getClaimExpiresAt())
                .claimedBy(entity.getClaimedBy())
                .queryAttempts(entity.getQueryAttempts())
                .lastQueryOutcome(entity.getLastQueryOutcome())
                .refundState(entity.getRefundState())
                .refundKind(entity.getRefundKind())
                .refundReason(entity.getRefundReason())
                .refundRequestedBy(entity.getRefundRequestedBy())
                .refundSubmitStartedAt(entity.getRefundSubmitStartedAt())
                .refundLastAttemptAt(entity.getRefundLastAttemptAt())
                .refundLastResponseCode(entity.getRefundLastResponseCode())
                .build();
    }
}
