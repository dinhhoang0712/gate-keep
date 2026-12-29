package com.ticketing.payment.application.service;

import com.ticketing.payment.application.port.FinancialCasePort;
import com.ticketing.payment.application.port.FinancialCasePort.FinancialCase;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.domain.exception.InvalidPaymentInputException;
import com.ticketing.payment.domain.exception.PaymentNotFoundException;
import com.ticketing.payment.domain.exception.PaymentNotRefundableException;
import com.ticketing.payment.domain.model.PaymentRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Set;
import java.util.UUID;

/**
 * ADMIN actions on financial cases (D-03, D-13). Dispositions are append-only; no administrative action can mark a payment REFUNDED
 * or close a real-provider obligation by note: only the provider-confirmed outcome (system) does that.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class AdminFinancialCaseApplicationService {

    public static final Set<String> ACTIONS = Set.of("RECORD_ACTION", "RECHECK_PROVIDER", "NON_FINANCIAL_CLOSE", "EXTERNAL_REFUND_RECORDED");

    private final FinancialCasePort cases;
    private final PaymentRequestRepositoryPort payments;
    private final Clock clock;

    public boolean acknowledge(UUID caseId, String actor, String reason) {
        FinancialCase c = cases.find(caseId).orElseThrow(() -> new PaymentNotFoundException(caseId.toString()));
        if ("CLOSED".equals(c.state())) {
            throw new PaymentNotRefundableException("The case is already closed");
        }
        return cases.acknowledge(caseId, actor, reason); // false = already acknowledged: idempotent
    }

    public FinancialCase disposition(UUID caseId, String action, String reason, String evidenceType, String evidenceReference, String actor) {
        if (!ACTIONS.contains(action)) {
            throw new InvalidPaymentInputException("Unsupported disposition action");
        }
        if (reason == null || reason.isBlank() || reason.trim().length() > 1000) {
            throw new InvalidPaymentInputException("A reason of at most 1000 characters is required");
        }
        FinancialCase c = cases.find(caseId).orElseThrow(() -> new PaymentNotFoundException(caseId.toString()));
        if ("CLOSED".equals(c.state())) {
            throw new PaymentNotRefundableException("The case is already closed");
        }
        PaymentRequest payment = payments.findByPaymentRequestId(c.paymentRequestId())
                .orElseThrow(() -> new PaymentNotFoundException(c.paymentRequestId().toString()));
        String newState = "ACTION_RECORDED";
        String closeReason = null;
        switch (action) {
            case "NON_FINANCIAL_CLOSE" -> {
                if (!"MOCK".equals(payment.getProvider()) && !"FREE".equals(payment.getProvider())) {
                    throw new PaymentNotRefundableException("A real-provider obligation cannot be closed by a note; only a provider-confirmed outcome closes it");
                }
                newState = "CLOSED";
                closeReason = "NON_FINANCIAL_MOCK";
            }
            case "EXTERNAL_REFUND_RECORDED" -> {
                if (blank(evidenceType) || blank(evidenceReference)) {
                    throw new InvalidPaymentInputException("Evidence type and reference are required to record an external refund");
                }
                // The payment stays as it is: REFUNDED is only ever written from a provider-confirmed refund.
            }
            case "RECHECK_PROVIDER" -> {
                payments.scheduleRecheck(payment.getPaymentRequestId(), clock.instant());
                newState = c.state();
            }
            default -> { }
        }
        cases.disposition(caseId, action, newState, closeReason, actor, reason.trim(), evidenceType, evidenceReference);
        return cases.find(caseId).orElseThrow();
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
