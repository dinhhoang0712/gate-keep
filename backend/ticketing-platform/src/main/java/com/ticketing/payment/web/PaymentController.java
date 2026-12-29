package com.ticketing.payment.web;

import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import com.ticketing.payment.application.port.OnlinePaymentUseCase;
import com.ticketing.payment.web.dto.CreatePaymentRequestRequest;
import com.ticketing.payment.web.dto.PaymentRequestResponse;
import com.ticketing.payment.web.dto.RefundPaymentRequest;
import com.ticketing.shared.web.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class PaymentController {

    private final CreatePaymentRequestUseCase createPaymentRequestUseCase;
    private final ObjectProvider<OnlinePaymentUseCase> onlinePayment;
    private final com.ticketing.payment.application.service.GetBuyerPaymentApplicationService buyerPayments;
    private final com.ticketing.payment.application.service.PaymentCapabilities capabilities;
    private final com.ticketing.shared.web.AuditRefusals refusals;

    @org.springframework.beans.factory.annotation.Value("${ticketing.require-verified-email:true}")
    private boolean requireVerifiedEmail;

    /** Requires the buyer who owns the reservation (anyone else gets 404). With the mock provider it
     * resolves synchronously; with VNPay it returns PENDING plus {@code paymentUrl} to redirect the
     * buyer to - the ticket transition happens later, via the outbox event a verified verdict publishes. */
    @PostMapping("/api/payment/requests")
    public ResponseEntity<PaymentRequestResponse> createPaymentRequest(@Valid @RequestBody CreatePaymentRequestRequest request,
                                                                        @AuthenticationPrincipal Jwt jwt,
                                                                        Authentication authentication,
                                                                        HttpServletRequest http) {
        // Current (Identity) verification state, not the JWT snapshot; enforced by the service for NEW payments only.
        boolean verified = !requireVerifiedEmail || AuthenticatedUser.emailVerified(jwt, authentication);
        var result = createPaymentRequestUseCase.createPaymentRequest(new CreatePaymentRequestCommand(
                AuthenticatedUser.email(jwt), request.reservationId(), request.forceOutcome(), clientIp(http), verified, request.method()));
        return ResponseEntity.status(HttpStatus.CREATED).body(PaymentRequestResponse.from(result));
    }

    /** Server-controlled payment methods for the checkout; the client never chooses a provider. */
    @GetMapping("/api/payment/capabilities")
    public com.ticketing.payment.web.dto.PaymentCapabilitiesResponse capabilities(@AuthenticationPrincipal Jwt jwt) {
        return com.ticketing.payment.web.dto.PaymentCapabilitiesResponse.from(capabilities.snapshotFor(AuthenticatedUser.email(jwt)));
    }

    /** Buyer polls the payment of one of their reservations (any provider, including MOCK and FREE). */
    @GetMapping("/api/payment/requests/by-reservation/{reservationId}")
    public PaymentRequestResponse getByReservation(@PathVariable UUID reservationId, @AuthenticationPrincipal Jwt jwt) {
        return PaymentRequestResponse.from(buyerPayments.getByReservation(reservationId, AuthenticatedUser.email(jwt)));
    }

    /** Buyer is back from the hosted page: ask the provider and settle now (IPN may lag or be unreachable). */
    @PostMapping("/api/payment/vnpay/sync/{txnRef}")
    public PaymentRequestResponse sync(@PathVariable String txnRef, @AuthenticationPrincipal Jwt jwt) {
        return PaymentRequestResponse.from(online().sync(txnRef, AuthenticatedUser.email(jwt)));
    }

    /** VNPay's server-to-server callback. Public by necessity - authenticity is the HMAC signature,
     * checked inside. Processed outcomes return HTTP 200 with RspCode; persistence failures propagate
     * as non-2xx so VNPay can retry the callback. */
    @GetMapping("/api/payment/vnpay/ipn")
    public Map<String, String> ipn(@RequestParam Map<String, String> params) {
        return online().handleIpn(params);
    }

    /** Admin: refund a completed online payment (also voids its tickets). */
    @PostMapping("/api/payment/requests/{paymentRequestId}/refund")
    public PaymentRequestResponse refund(@PathVariable UUID paymentRequestId, @Valid @RequestBody RefundPaymentRequest request,
                                         @AuthenticationPrincipal Jwt jwt) {
        // A refused refund (not found / not refundable) is audited as PAYMENT_REFUND_REQUESTED DENIED outside any transaction.
        return PaymentRequestResponse.from(refusals.around("PAYMENT_REFUND_REQUESTED", "PAYMENT", paymentRequestId, null,
                () -> online().refund(paymentRequestId, AuthenticatedUser.email(jwt), request.reason())));
    }

    private OnlinePaymentUseCase online() {
        OnlinePaymentUseCase u = onlinePayment.getIfAvailable();
        if (u == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Online payments are not enabled");
        }
        return u;
    }

    /** Servlet's remote address: RateLimitFilter's trusted-proxy handling is the only place that
     * decides whether X-Forwarded-For is believable; here VNPay only wants an informational IP. */
    private static String clientIp(HttpServletRequest http) {
        return http.getRemoteAddr();
    }
}
