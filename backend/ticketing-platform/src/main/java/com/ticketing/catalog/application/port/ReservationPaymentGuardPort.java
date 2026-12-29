package com.ticketing.catalog.application.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Payment decisions used by catalog while it holds the reservation lock. */
public interface ReservationPaymentGuardPort {
    boolean protectsFromCancellation(UUID reservationId);

    boolean allowsIssuing(UUID reservationId);

    /** The reservation payment's provider name (MOCK, FREE, VNPAY...), if it has a payment; read-only. */
    java.util.Optional<String> paymentProvider(UUID reservationId);

    /** The reservation's payment status name (PENDING, COMPLETED, FAILED, REFUND_REQUIRED, REFUNDED), if it has a payment. */
    java.util.Optional<String> paymentStatus(UUID reservationId);

    /**
     * RB-1: records a captured-but-unfulfillable payment as REFUND_REQUIRED (durable, actionable obligation).
     * Returns false when the payment is not a real capture (e.g. FREE, amount 0). Caller holds the reservation lock.
     */
    boolean markCapturedForRefund(UUID reservationId, String reason);

    /**
     * Holds the expiry sweep may release: RESERVED, and either lapsed ({@code now >= expiresAt}) or belonging to a
     * CANCELLED event, with no PENDING/COMPLETED payment (REFUND_REQUIRED does not protect a hold). Keyset-paged by the
     * reservation's anchor ticket id so protected holds can never starve eligible ones. Candidates only: the release
     * use case re-verifies everything under locks.
     */
    List<HoldCandidate> findReleasableHolds(Instant now, long afterAnchorId, int limit);

    /**
     * F6-09 / DEC-B06-09: links an administrative ticket VOID to the order's NON-FINANCIAL (MOCK/FREE) open financial
     * cases: appends an audited disposition (actor, reason, ticket reference) and, once no ticket of the order is
     * ISSUED/RESERVED any more, closes the case NON_FINANCIAL_CLOSE. Never touches a real-provider (VNPAY) payment, never
     * writes REFUNDED and never creates a refund. Idempotent per ticket. Returns the number of cases touched.
     */
    int recordNonFinancialTicketDisposition(UUID reservationId, UUID ticketId, String actor, String reason, boolean orderFullyInactive);

    long latestPaymentId();

    List<ReservationCandidate> findPaidReservationsAwaitingIssuance(Instant completedBefore, long afterId, long throughId, int limit);

    List<ReservationCandidate> findRefundedReservationsAwaitingRevocation(long afterId, long throughId, int limit);

    record HoldCandidate(UUID reservationId, long anchorId) {
    }

    record ReservationCandidate(long paymentId, UUID reservationId) {
    }
}
