package com.ticketing.payment.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;

public interface SpringDataPaymentRequestJpaRepository extends JpaRepository<PaymentRequestEntity, Long> {
    Optional<PaymentRequestEntity> findByReservationId(UUID reservationId);

    Optional<PaymentRequestEntity> findByTxnRef(String txnRef);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE PaymentRequestEntity p SET p.status = :status, p.completedAt = :completedAt, "
            + "p.providerTxnNo = :providerTxnNo, p.providerPaidAt = :providerPaidAt, p.failureReason = :failureReason, "
            + "p.reconciliationState = :reconciliationState, p.nextQueryAt = :nextQueryAt, p.claimedBy = null, p.claimExpiresAt = null "
            + "WHERE p.paymentRequestId = :paymentRequestId AND p.status = :expectedStatus")
    int updateSettlement(@Param("paymentRequestId") UUID paymentRequestId,
                        @Param("expectedStatus") String expectedStatus,
                        @Param("status") String status,
                        @Param("completedAt") Instant completedAt,
                        @Param("providerTxnNo") String providerTxnNo,
                        @Param("providerPaidAt") String providerPaidAt,
                        @Param("failureReason") String failureReason,
                        @Param("reconciliationState") String reconciliationState,
                        @Param("nextQueryAt") Instant nextQueryAt);

    /** RB-1: a genuine capture (not FREE) that cannot be fulfilled becomes a durable refund obligation. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE PaymentRequestEntity p SET p.status = 'REFUND_REQUIRED', p.failureReason = :reason "
            + "WHERE p.reservationId = :reservationId AND p.status = 'COMPLETED' AND p.amountCents > 0 AND p.provider <> 'FREE'")
    int markRefundRequiredIfCaptured(@Param("reservationId") UUID reservationId, @Param("reason") String reason);

    Optional<PaymentRequestEntity> findByPaymentRequestId(UUID paymentRequestId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PaymentRequestEntity p WHERE p.paymentRequestId = :paymentRequestId")
    Optional<PaymentRequestEntity> findByPaymentRequestIdForUpdate(@Param("paymentRequestId") UUID paymentRequestId);

    @Query("SELECT COALESCE(MAX(p.id), 0) FROM PaymentRequestEntity p")
    long latestPaymentId();

    @Query("SELECT p FROM PaymentRequestEntity p WHERE p.id > :afterId AND p.id <= :throughId AND p.provider = 'VNPAY' AND p.status = 'PENDING' "
            + "AND (p.createdAt <= :createdBefore OR p.payExpiresAt <= :expiresBefore) ORDER BY p.id")
    List<PaymentRequestEntity> findPendingPayments(@Param("createdBefore") Instant createdBefore,
            @Param("expiresBefore") Instant expiresBefore, @Param("afterId") long afterId, @Param("throughId") long throughId, Pageable page);

    @Query("SELECT p FROM PaymentRequestEntity p WHERE p.provider = 'VNPAY' AND p.status = 'FAILED' "
            + "AND p.failureReason = :reason AND p.completedAt >= :since AND p.id > :afterId AND p.id <= :throughId ORDER BY p.id")
    List<PaymentRequestEntity> findRecentFailedPayments(@Param("reason") String reason, @Param("since") Instant since,
            @Param("afterId") long afterId, @Param("throughId") long throughId, Pageable page);

    @Query("SELECT p FROM PaymentRequestEntity p WHERE p.provider = 'VNPAY' AND p.refundRequestId IS NOT NULL "
            + "AND p.refundRejected = false AND p.status IN ('COMPLETED', 'REFUND_REQUIRED') "
            + "AND p.refundRequestedAt <= :startedBefore AND p.id > :afterId AND p.id <= :throughId ORDER BY p.id")
    List<PaymentRequestEntity> findUnconfirmedRefunds(@Param("startedBefore") Instant startedBefore,
            @Param("afterId") long afterId, @Param("throughId") long throughId, Pageable page);

    @Query("SELECT p FROM PaymentRequestEntity p WHERE p.provider = 'VNPAY' AND p.status = 'REFUND_REQUIRED' "
            + "AND p.refundRequestId IS NULL AND p.id > :afterId AND p.id <= :throughId ORDER BY p.id")
    List<PaymentRequestEntity> findPaymentsAwaitingRefund(@Param("afterId") long afterId, @Param("throughId") long throughId, Pageable page);

    @Query(value = """
            SELECT p.* FROM payment_requests p
            WHERE p.status = 'COMPLETED' AND p.completed_at <= :completedBefore AND p.id > :afterId AND p.id <= :throughId
                AND EXISTS (SELECT 1 FROM tickets t WHERE t.reservation_id = p.reservation_id AND t.status = 'RESERVED')
            ORDER BY p.id LIMIT :limit
            """, nativeQuery = true)
    List<PaymentRequestEntity> findPaidReservationsAwaitingIssuance(@Param("completedBefore") Instant completedBefore,
            @Param("afterId") long afterId, @Param("throughId") long throughId, @Param("limit") int limit);

    @Query(value = """
            SELECT p.* FROM payment_requests p
            WHERE p.status = 'REFUNDED' AND p.id > :afterId AND p.id <= :throughId
                AND EXISTS (SELECT 1 FROM tickets t WHERE t.reservation_id = p.reservation_id
                    AND t.status IN ('RESERVED', 'ISSUED'))
            ORDER BY p.id LIMIT :limit
            """, nativeQuery = true)
    List<PaymentRequestEntity> findRefundedReservationsAwaitingRevocation(@Param("afterId") long afterId,
            @Param("throughId") long throughId, @Param("limit") int limit);

    @Query("SELECT p.status FROM PaymentRequestEntity p WHERE p.reservationId = :reservationId")
    Optional<String> findStatusByReservationId(@Param("reservationId") UUID reservationId);

    /** Durable reconciliation claim: due rows (or rows whose claim expired after a crash), skipping rows another worker holds. */
    @Query(value = """
            SELECT p.* FROM payment_requests p
            WHERE p.provider = 'VNPAY' AND (
                  (p.reconciliation_state IN ('SCHEDULED', 'UNRESOLVED') AND p.next_query_at <= :now)
               OR (p.reconciliation_state = 'CLAIMED' AND p.claim_expires_at <= :now))
            ORDER BY COALESCE(p.last_query_at, p.created_at), p.id
            LIMIT :limit FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<PaymentRequestEntity> lockDueForReconciliation(@Param("now") Instant now, @Param("limit") int limit);

    /** Records the outcome of one provider query only while this worker still owns the claim (a settlement already released it). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE payment_requests SET reconciliation_state = :newState, next_query_at = :nextQueryAt, last_query_at = :now,
                query_attempts = query_attempts + 1, last_query_outcome = :outcome,
                unresolved_since = CASE WHEN :markUnresolved THEN COALESCE(unresolved_since, :now) ELSE unresolved_since END,
                claimed_by = NULL, claim_expires_at = NULL
            WHERE payment_request_id = :id AND reconciliation_state = 'CLAIMED' AND claimed_by = :worker
            """, nativeQuery = true)
    int recordQueryOutcome(@Param("id") UUID id, @Param("worker") String worker, @Param("now") Instant now,
                           @Param("outcome") String outcome, @Param("newState") String newState,
                           @Param("nextQueryAt") Instant nextQueryAt, @Param("markUnresolved") boolean markUnresolved);

    /** Marks an unresolved observation on a payment that is not being worked through a claim (IPN / buyer sync). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE payment_requests SET unresolved_since = COALESCE(unresolved_since, :now),
                reconciliation_state = CASE WHEN reconciliation_state = 'CLAIMED' THEN reconciliation_state ELSE 'UNRESOLVED' END,
                next_query_at = CASE WHEN reconciliation_state = 'CLAIMED' THEN next_query_at ELSE :nextQueryAt END
            WHERE payment_request_id = :id AND status IN ('PENDING', 'FAILED')
            """, nativeQuery = true)
    int markUnresolved(@Param("id") UUID id, @Param("now") Instant now, @Param("nextQueryAt") Instant nextQueryAt);

    /** Claims whose owner crashed are re-exposed by lockDueForReconciliation; this is the count used by monitoring. */
    @Query("SELECT COUNT(p) FROM PaymentRequestEntity p WHERE p.reconciliationState = 'CLAIMED' AND p.claimExpiresAt <= :now")
    long countAbandonedClaims(@Param("now") Instant now);

    /** Exactly-once gate before the provider command: only the caller that moves CLAIMED to SUBMITTING may send it. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE PaymentRequestEntity p SET p.refundState = 'SUBMITTING', p.refundSubmitStartedAt = :now, p.refundLastAttemptAt = :now "
            + "WHERE p.paymentRequestId = :id AND p.refundState = 'CLAIMED'")
    int markRefundSubmitting(@Param("id") UUID id, @Param("now") Instant now);

    /** ADMIN asks for an early provider recheck; only payments still on the reconciliation schedule are affected. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE PaymentRequestEntity p SET p.nextQueryAt = :now WHERE p.paymentRequestId = :id AND p.reconciliationState IN ('SCHEDULED', 'UNRESOLVED')")
    int scheduleRecheck(@Param("id") UUID id, @Param("now") Instant now);
}
