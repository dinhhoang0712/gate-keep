package com.ticketing.payment.application.port;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Durable financial cases and their append-only dispositions (D-03). */
public interface FinancialCasePort {

    String UNRESOLVED_COLLECTION = "UNRESOLVED_COLLECTION";
    String POSSIBLE_CAPTURE_AMBIGUOUS = "POSSIBLE_CAPTURE_AMBIGUOUS";
    String AMOUNT_MISMATCH_CAPTURED = "AMOUNT_MISMATCH_CAPTURED";
    String REFUND_REQUIRED_OBLIGATION = "REFUND_REQUIRED_OBLIGATION";
    String CAPTURE_ON_CANCELLED_EVENT_ISSUED = "CAPTURE_ON_CANCELLED_EVENT_ISSUED";
    String REFUND_REJECTED = "REFUND_REJECTED";
    String REFUND_UNCONFIRMED = "REFUND_UNCONFIRMED";

    record CaseDraft(UUID paymentRequestId, UUID reservationId, String caseType, String dedupKey, String severity,
                     String providerEnvironment, String summary) {
    }

    record FinancialCase(UUID caseId, UUID paymentRequestId, UUID reservationId, String caseType, String severity, String state,
                         String providerEnvironment, Instant openedAt, Instant ackDueAt, Instant actionDueAt,
                         Instant acknowledgedAt, String acknowledgedBy, Instant closedAt, String closeReason, String summary,
                         boolean overdue) {
    }

    record Disposition(long dispositionId, UUID caseId, String action, String actor, String actorRole, Instant occurredAt,
                       String reason, String evidenceType, String evidenceReference, String previousState, String newState) {
    }

    /** Opens the case unless a non-closed case of the same (payment, type, dedup key) exists; true when a new case was opened. */
    boolean open(CaseDraft draft);

    /** System-closes the payment's open cases of these types with the given reason; returns how many closed. */
    int closeOpen(UUID paymentRequestId, Collection<String> caseTypes, String closeReason);

    List<FinancialCase> list(String state, String caseType, String severity, boolean overdueOnly, int page, int size);

    long count(String state, String caseType, String severity, boolean overdueOnly);

    Optional<FinancialCase> find(UUID caseId);

    List<FinancialCase> findForPayment(UUID paymentRequestId);

    List<Disposition> dispositions(UUID caseId);

    /** Idempotent acknowledge; returns false when the case is already acknowledged or closed. */
    boolean acknowledge(UUID caseId, String actor, String reason);

    /** Appends an ADMIN disposition and moves the case state; the caller has validated the action. */
    boolean disposition(UUID caseId, String action, String newState, String closeReason, String actor, String reason,
                        String evidenceType, String evidenceReference);
}
