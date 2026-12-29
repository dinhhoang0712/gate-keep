package com.ticketing.payment.infrastructure.catalog;

import com.ticketing.catalog.application.port.ReservationPaymentGuardPort;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class ReservationPaymentGuardAdapter implements ReservationPaymentGuardPort {

    private final PaymentRequestRepositoryPort paymentRequestRepositoryPort;
    private final com.ticketing.payment.application.port.FinancialCasePort financialCases;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    @Override
    public boolean protectsFromCancellation(UUID reservationId) {
        return paymentRequestRepositoryPort.findStatusByReservationId(reservationId)
                .filter(status -> status == PaymentStatus.PENDING || status == PaymentStatus.COMPLETED)
                .isPresent();
    }

    @Override
    public java.util.Optional<String> paymentStatus(UUID reservationId) {
        return paymentRequestRepositoryPort.findStatusByReservationId(reservationId).map(Enum::name);
    }

    @Override
    public java.util.Optional<String> paymentProvider(UUID reservationId) {
        return paymentRequestRepositoryPort.findByReservationId(reservationId).map(p -> p.getProvider());
    }

    @Override
    public boolean allowsIssuing(UUID reservationId) {
        return paymentRequestRepositoryPort.findStatusByReservationId(reservationId)
                .filter(PaymentStatus.COMPLETED::equals)
                .isPresent();
    }

    @Override
    public boolean markCapturedForRefund(UUID reservationId, String reason) {
        boolean marked = paymentRequestRepositoryPort.markRefundRequiredIfCaptured(reservationId, reason);
        if (marked) { // RB-1: the obligation is durable and visible, for MOCK (non-financial disposition) and VNPAY alike
            paymentRequestRepositoryPort.findByReservationId(reservationId).ifPresent(p -> financialCases.open(
                    new com.ticketing.payment.application.port.FinancialCasePort.CaseDraft(p.getPaymentRequestId(), reservationId,
                            com.ticketing.payment.application.port.FinancialCasePort.REFUND_REQUIRED_OBLIGATION, "-", "HIGH",
                            p.getProviderEnvironment(), reason)));
        }
        return marked;
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<HoldCandidate> findReleasableHolds(Instant now, long afterAnchorId, int limit) {
        List<Object[]> rows = entityManager.createNativeQuery("""
                SELECT t.reservation_id, MIN(t.id) AS anchor_id
                FROM tickets t JOIN events e ON e.event_id = t.event_id
                WHERE t.status = 'RESERVED' AND t.reservation_id IS NOT NULL
                  AND (t.reservation_expires_at <= ?1 OR e.status = 'CANCELLED')
                  AND NOT EXISTS (SELECT 1 FROM payment_requests p WHERE p.reservation_id = t.reservation_id
                                  AND p.status IN ('PENDING', 'COMPLETED'))
                GROUP BY t.reservation_id
                HAVING MIN(t.id) > ?2
                ORDER BY anchor_id
                LIMIT ?3
                """)
                .setParameter(1, now).setParameter(2, afterAnchorId).setParameter(3, limit).getResultList();
        return rows.stream().map(r -> new HoldCandidate((UUID) r[0], ((Number) r[1]).longValue())).toList();
    }

    @Override
    public int recordNonFinancialTicketDisposition(UUID reservationId, UUID ticketId, String actor, String reason, boolean orderFullyInactive) {
        PaymentRequest p = paymentRequestRepositoryPort.findByReservationId(reservationId).orElse(null);
        if (p == null || !("MOCK".equals(p.getProvider()) || "FREE".equals(p.getProvider()))) {
            return 0; // real-provider obligations are only ever resolved by provider-confirmed outcomes
        }
        String marker = ticketId.toString();
        int touched = 0;
        for (var c : financialCases.findForPayment(p.getPaymentRequestId())) {
            if ("CLOSED".equals(c.state())) continue;
            boolean already = financialCases.dispositions(c.caseId()).stream()
                    .anyMatch(d -> "TICKET_VOID".equals(d.evidenceType()) && marker.equals(d.evidenceReference()));
            if (!already) {
                financialCases.disposition(c.caseId(), "RECORD_ACTION", "ACTION_RECORDED", null, actor, reason, "TICKET_VOID", marker);
                touched++;
            }
            if (orderFullyInactive) {
                if (financialCases.disposition(c.caseId(), "NON_FINANCIAL_CLOSE", "CLOSED", "NON_FINANCIAL_MOCK", actor,
                        "all tickets of the non-financial order are no longer usable: " + reason, "TICKET_VOID", marker)) {
                    touched++;
                }
            }
        }
        return touched;
    }

    @Override
    public long latestPaymentId() {
        return paymentRequestRepositoryPort.latestPaymentId();
    }

    @Override
    public List<ReservationCandidate> findPaidReservationsAwaitingIssuance(Instant completedBefore, long afterId,
            long throughId, int limit) {
        return paymentRequestRepositoryPort.findPaidReservationsAwaitingIssuance(completedBefore, afterId, throughId, limit).stream()
                .map(ReservationPaymentGuardAdapter::candidate).toList();
    }

    @Override
    public List<ReservationCandidate> findRefundedReservationsAwaitingRevocation(long afterId, long throughId, int limit) {
        return paymentRequestRepositoryPort.findRefundedReservationsAwaitingRevocation(afterId, throughId, limit).stream()
                .map(ReservationPaymentGuardAdapter::candidate).toList();
    }

    private static ReservationCandidate candidate(PaymentRequest payment) {
        return new ReservationCandidate(payment.getId(), payment.getReservationId());
    }
}
