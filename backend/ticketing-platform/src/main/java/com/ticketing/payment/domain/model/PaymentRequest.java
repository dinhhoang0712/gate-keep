package com.ticketing.payment.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentRequest {
    private Long id;
    private UUID paymentRequestId;
    /** UNIQUE - one payment attempt per reservation; a repeated request for the same
     * reservation returns the existing outcome instead of processing twice (see
     * CreatePaymentRequestApplicationService). */
    private UUID reservationId;
    private long amountCents;
    private PaymentStatus status;
    private Instant createdAt;
    private Instant completedAt;
    /** MOCK (synchronous, no real money) or VNPAY. */
    private String provider;
    /** Our reference at the provider (vnp_TxnRef); null for MOCK. */
    private String txnRef;
    private String providerTxnNo;
    /** Provider-format timestamps (yyyyMMddHHmmss, GMT+7) kept verbatim - the provider's follow-up
     * APIs (query, refund) require the original value, not a reformatted instant. */
    private String providerCreatedAt;
    private String providerPaidAt;
    private Instant payExpiresAt;
    private String failureReason;
    private Instant refundedAt;
    private UUID refundRequestId;
    private Instant refundRequestedAt;
    private boolean refundRejected;
    /** MOCK_SIMULATED, FREE, VNPAY_SANDBOX, VNPAY_PRODUCTION or UNKNOWN_LEGACY; set once at creation (D-08). */
    private String providerEnvironment;
    /** Durable reconciliation bookkeeping, separate from the payment status (D-02). */
    private String reconciliationState;
    private Instant nextQueryAt;
    private Instant lastQueryAt;
    private Instant unresolvedSince;
    private Instant claimExpiresAt;
    private String claimedBy;
    private int queryAttempts;
    private String lastQueryOutcome;
    /** Refund-processing state, separate from the payment status: NONE, CLAIMED, SUBMITTING, UNCONFIRMED, CONFIRMED, REJECTED. */
    private String refundState;
    private String refundKind;
    private String refundReason;
    private String refundRequestedBy;
    private Instant refundSubmitStartedAt;
    private Instant refundLastAttemptAt;
    private String refundLastResponseCode;
    /** Hosted payment page to send the buyer to; derived on demand, never persisted. */
    private String paymentUrl;
}
