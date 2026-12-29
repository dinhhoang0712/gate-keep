package com.ticketing.payment.web.dto;

import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;

import java.time.Instant;
import java.util.UUID;

public record PaymentRequestResponse(
        UUID paymentRequestId,
        UUID reservationId,
        long amountCents,
        String status,
        Instant createdAt,
        Instant completedAt,
        String provider,
        /** Online providers only: reference to poll/sync by after returning from the hosted page. */
        String txnRef,
        /** Present while the hosted payment is still open: send the buyer here. */
        String paymentUrl,
        String failureReason,
        /** Additive: the buyer-facing payment method (MOCK, FREE or VNPAY). */
        String method,
        /** Additive: buyer-safe detailed state; clients render this, never failureReason or browser return parameters. */
        String statusDetail
) {
    public static PaymentRequestResponse from(PaymentRequest p) {
        return new PaymentRequestResponse(p.getPaymentRequestId(), p.getReservationId(), p.getAmountCents(),
                p.getStatus().name(), p.getCreatedAt(), p.getCompletedAt(), p.getProvider(), p.getTxnRef(),
                p.getPaymentUrl(), p.getFailureReason(), p.getProvider(), statusDetail(p, Instant.now()));
    }

    /**
     * AWAITING_PAYMENT (inside the window), UNDER_REVIEW (outcome not established: protected, never "failed"), PAID, FAILED (definitive),
     * REFUND_PENDING (a captured amount is owed), REFUND_PROCESSING (a refund claim is in flight), REFUNDED.
     */
    static String statusDetail(PaymentRequest p, Instant now) {
        PaymentStatus status = p.getStatus();
        String refund = p.getRefundState() == null ? "NONE" : p.getRefundState();
        return switch (status) {
            case PENDING -> p.getUnresolvedSince() != null || (p.getPayExpiresAt() != null && !p.getPayExpiresAt().isAfter(now))
                    ? "UNDER_REVIEW" : "AWAITING_PAYMENT";
            case COMPLETED -> "CLAIMED".equals(refund) || "SUBMITTING".equals(refund) || "UNCONFIRMED".equals(refund) ? "REFUND_PROCESSING" : "PAID";
            case FAILED -> "FAILED";
            case REFUND_REQUIRED -> "CLAIMED".equals(refund) || "SUBMITTING".equals(refund) || "UNCONFIRMED".equals(refund)
                    ? "REFUND_PROCESSING" : "REFUND_PENDING";
            case REFUNDED -> "REFUNDED";
        };
    }
}
