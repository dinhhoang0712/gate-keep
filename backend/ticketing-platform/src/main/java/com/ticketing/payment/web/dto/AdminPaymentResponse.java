package com.ticketing.payment.web.dto;

import com.ticketing.payment.domain.model.PaymentRequest;

import java.time.Instant;
import java.util.UUID;

/** ADMIN view of a payment. Contains no secrets, signatures or raw provider payloads. */
public record AdminPaymentResponse(
        UUID paymentRequestId, UUID reservationId, long amountCents, String status, String statusDetail, Instant createdAt,
        Instant completedAt, String provider, String providerEnvironment, String txnRef, String providerTxnNo, String failureReason,
        String reconciliationState, Instant nextQueryAt, Instant lastQueryAt, Instant unresolvedSince, int queryAttempts,
        String lastQueryOutcome, String refundState, String refundKind, String refundReason, String refundRequestedBy,
        Instant refundRequestedAt, Instant refundedAt) {

    public static AdminPaymentResponse from(PaymentRequest p) {
        return new AdminPaymentResponse(p.getPaymentRequestId(), p.getReservationId(), p.getAmountCents(), p.getStatus().name(),
                PaymentRequestResponse.statusDetail(p, Instant.now()), p.getCreatedAt(), p.getCompletedAt(), p.getProvider(),
                p.getProviderEnvironment(), p.getTxnRef(), p.getProviderTxnNo(), p.getFailureReason(), p.getReconciliationState(),
                p.getNextQueryAt(), p.getLastQueryAt(), p.getUnresolvedSince(), p.getQueryAttempts(), p.getLastQueryOutcome(),
                p.getRefundState(), p.getRefundKind(), p.getRefundReason(), p.getRefundRequestedBy(), p.getRefundRequestedAt(),
                p.getRefundedAt());
    }
}
