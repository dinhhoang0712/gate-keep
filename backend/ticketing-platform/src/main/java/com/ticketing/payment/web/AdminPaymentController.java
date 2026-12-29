package com.ticketing.payment.web;

import com.ticketing.payment.application.port.AdminPaymentQueryPort;
import com.ticketing.payment.application.port.FinancialCasePort;
import com.ticketing.payment.application.port.GetAdminPaymentUseCase;
import com.ticketing.payment.application.port.ProviderEventPort;
import com.ticketing.payment.application.service.AdminFinancialCaseApplicationService;
import com.ticketing.payment.domain.exception.PaymentNotFoundException;
import com.ticketing.payment.web.dto.AdminPaymentResponse;
import com.ticketing.payment.web.dto.PageResponse;
import com.ticketing.shared.web.AuditRefusals;
import com.ticketing.shared.web.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Global financial views require ROLE_ADMIN in SecurityConfig (and a current-authority check); buyer endpoints retain ownership checks. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/payments")
public class AdminPaymentController {
    private static final int MAX_PAGE_SIZE = 100;

    private final GetAdminPaymentUseCase payments;
    private final AdminPaymentQueryPort query;
    private final FinancialCasePort cases;
    private final ProviderEventPort events;
    private final AdminFinancialCaseApplicationService caseActions;
    private final AuditRefusals refusals;

    public record AcknowledgeRequest(@Size(max = 1000) String reason) {
    }

    public record DispositionRequest(@NotBlank String action, @NotBlank @Size(max = 1000) String reason,
                                     @Size(max = 40) String evidenceType, @Size(max = 500) String evidenceReference) {
    }

    public record CaseDetail(FinancialCasePort.FinancialCase financialCase, List<FinancialCasePort.Disposition> dispositions,
                             AdminPaymentResponse payment) {
    }

    @GetMapping
    public PageResponse<AdminPaymentResponse> list(@RequestParam(required = false) String status, @RequestParam(required = false) String provider,
                                                   @RequestParam(required = false) String environment,
                                                   @RequestParam(required = false) String reconciliationState,
                                                   @RequestParam(required = false) String refundState, @RequestParam(required = false) String q,
                                                   @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        var filter = new AdminPaymentQueryPort.Filter(status, provider, environment, reconciliationState, refundState, q);
        return new PageResponse<>(query.search(filter, safePage, safeSize).stream().map(AdminPaymentResponse::from).toList(),
                safePage, safeSize, query.count(filter));
    }

    @GetMapping("/by-reservation/{reservationId}")
    public AdminPaymentResponse byReservation(@PathVariable UUID reservationId) {
        return AdminPaymentResponse.from(payments.getByReservation(reservationId));
    }

    @GetMapping("/financial-cases")
    public PageResponse<FinancialCasePort.FinancialCase> financialCases(@RequestParam(required = false) String state,
            @RequestParam(required = false) String type, @RequestParam(required = false) String severity,
            @RequestParam(defaultValue = "false") boolean overdue, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        return new PageResponse<>(cases.list(state, type, severity, overdue, safePage, safeSize), safePage, safeSize,
                cases.count(state, type, severity, overdue));
    }

    @GetMapping("/financial-cases/{caseId}")
    public CaseDetail financialCase(@PathVariable UUID caseId) {
        var c = cases.find(caseId).orElseThrow(() -> new PaymentNotFoundException(caseId.toString()));
        return new CaseDetail(c, cases.dispositions(caseId), AdminPaymentResponse.from(payments.getByPaymentId(c.paymentRequestId())));
    }

    @PostMapping("/financial-cases/{caseId}/acknowledge")
    public CaseDetail acknowledge(@PathVariable UUID caseId, @Valid @RequestBody(required = false) AcknowledgeRequest request,
                                  @AuthenticationPrincipal Jwt jwt) {
        refusals.around("FINANCIAL_CASE_ACKNOWLEDGED", "FINANCIAL_CASE", caseId, null,
                () -> caseActions.acknowledge(caseId, AuthenticatedUser.email(jwt), request == null ? null : request.reason()));
        return financialCase(caseId);
    }

    @PostMapping("/financial-cases/{caseId}/dispositions")
    public CaseDetail disposition(@PathVariable UUID caseId, @Valid @RequestBody DispositionRequest request, @AuthenticationPrincipal Jwt jwt) {
        refusals.around("FINANCIAL_CASE_DISPOSITION", "FINANCIAL_CASE", caseId, null, () -> caseActions.disposition(caseId, request.action(),
                request.reason(), request.evidenceType(), request.evidenceReference(), AuthenticatedUser.email(jwt)));
        return financialCase(caseId);
    }

    @GetMapping("/{paymentRequestId}")
    public AdminPaymentResponse byPaymentId(@PathVariable UUID paymentRequestId) {
        return AdminPaymentResponse.from(payments.getByPaymentId(paymentRequestId));
    }

    @GetMapping("/{paymentRequestId}/provider-events")
    public List<ProviderEventPort.Stored> providerEvents(@PathVariable UUID paymentRequestId) {
        payments.getByPaymentId(paymentRequestId); // 404 for an unknown payment
        return events.forPayment(paymentRequestId);
    }

    @GetMapping("/{paymentRequestId}/financial-cases")
    public List<FinancialCasePort.FinancialCase> casesOfPayment(@PathVariable UUID paymentRequestId) {
        payments.getByPaymentId(paymentRequestId);
        return cases.findForPayment(paymentRequestId);
    }
}
