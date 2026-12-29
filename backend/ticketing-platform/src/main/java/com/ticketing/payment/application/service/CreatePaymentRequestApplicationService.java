package com.ticketing.payment.application.service;

import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import com.ticketing.payment.application.port.OnlinePaymentPort;
import com.ticketing.payment.application.port.PaymentGatewayPort;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.application.port.ReservationPricingPort;
import com.ticketing.payment.domain.exception.ForceOutcomeNotAllowedException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import com.ticketing.payment.domain.event.PaymentCompletedEvent;
import com.ticketing.payment.domain.event.PaymentFailedEvent;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.exception.PaymentEmailNotVerifiedException;
import com.ticketing.payment.domain.exception.InvalidPaymentInputException;
import com.ticketing.payment.domain.exception.PaymentMethodConflictException;
import com.ticketing.payment.domain.exception.PaymentMethodForbiddenException;
import com.ticketing.payment.domain.exception.PaymentMethodUnavailableException;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import com.ticketing.shared.domain.AuditFact;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Creates and immediately resolves a mock payment for a reservation, in one call: no webhook, no
 * polling - {@link PaymentGatewayPort} is synchronous (there is no real gateway behind it), so the
 * outcome is known before this method returns. The outbox event published here is what actually
 * drives the ticket side of things ({@code catalog.infrastructure.messaging.PaymentEventListener}
 * -> confirm/cancel the reservation); the {@link PaymentRequest} returned to the caller is purely
 * for the buyer's own UI feedback, not what issues the ticket.
 */
@Service
@Slf4j
@Transactional
public class CreatePaymentRequestApplicationService implements CreatePaymentRequestUseCase {

    private final PaymentRequestRepositoryPort paymentRequestRepositoryPort;
    private final PaymentGatewayPort paymentGatewayPort;
    private final OutboxEventPublisherPort outboxEventPublisherPort;
    private final ReservationPricingPort reservationPricingPort;
    /** Present only when VNPay is enabled by configuration (see {@link PaymentCapabilities}); MOCK needs no bean. */
    private final ObjectProvider<OnlinePaymentPort> onlinePaymentProvider;
    private final PaymentCapabilities capabilities;
    private final AuditPort audit;

    public CreatePaymentRequestApplicationService(PaymentRequestRepositoryPort paymentRequestRepositoryPort,
                                                  PaymentGatewayPort paymentGatewayPort,
                                                  OutboxEventPublisherPort outboxEventPublisherPort,
                                                  ReservationPricingPort reservationPricingPort,
                                                  ObjectProvider<OnlinePaymentPort> onlinePaymentProvider,
                                                  PaymentCapabilities capabilities,
                                                  AuditPort audit) {
        this.audit = audit;
        this.paymentRequestRepositoryPort = paymentRequestRepositoryPort;
        this.paymentGatewayPort = paymentGatewayPort;
        this.outboxEventPublisherPort = outboxEventPublisherPort;
        this.reservationPricingPort = reservationPricingPort;
        this.onlinePaymentProvider = onlinePaymentProvider;
        this.capabilities = capabilities;
    }

    /** forceOutcome is a demo/test hook - a real deployment must not let any caller pick the result. */
    /** VNPAY_SANDBOX or VNPAY_PRODUCTION: declared by configuration, never trusted from a client (D-08). */
    private String vnpayEnvironment() {
        return capabilities.vnpayEnvironment();
    }

    @Value("${ticketing.payment.allow-force-outcome:false}")
    private boolean allowForceOutcome;

    @Override
    public PaymentRequest createPaymentRequest(CreatePaymentRequestCommand command) {
        reservationPricingPort.lockReservationForNewPayment(command.reservationId());
        // Ownership first, even on the idempotent replay path: knowing a reservation id must not
        // let someone else read (or trigger) its payment.
        reservationPricingPort.assertOwnedBy(command.reservationId(), command.requesterEmail());
        OnlinePaymentPort online = onlinePaymentProvider.getIfAvailable();
        return paymentRequestRepositoryPort.findByReservationId(command.reservationId())
                .map(existing -> replay(existing, online, command))   // recovery of an existing obligation is never gated
                .orElseGet(() -> createNew(command, online));
    }

    /** Idempotent replay: the existing payment is returned as it is. A request naming a different method never converts it. */
    private PaymentRequest replay(PaymentRequest existing, OnlinePaymentPort online, CreatePaymentRequestCommand command) {
        String requested = command.method();
        if (requested != null && !requested.isBlank() && !requested.trim().equalsIgnoreCase(existing.getProvider())
                && !"FREE".equals(existing.getProvider())) {
            throw new PaymentMethodConflictException("A " + existing.getProvider() + " payment already exists for this reservation");
        }
        if (requested != null && !requested.isBlank() && "FREE".equals(existing.getProvider())
                && !requested.trim().equalsIgnoreCase("FREE")) {
            throw new PaymentMethodConflictException("The reservation was completed without a payment method");
        }
        return withFreshUrl(existing, online, command);
    }

    private PaymentRequest createNew(CreatePaymentRequestCommand command, OnlinePaymentPort online) {
        // Only NEW payment creation needs a verified email (BRule-004); checked before the quote,
        // any provider call or any write, so a rejection leaves no trace.
        if (!command.emailVerified()) {
            throw new PaymentEmailNotVerifiedException();
        }
        String requested = command.method() == null || command.method().isBlank() ? null : command.method().trim().toUpperCase();
        if (requested != null && !requested.equals("VNPAY") && !requested.equals("MOCK")) {
            throw new InvalidPaymentInputException("The payment method must be VNPAY or MOCK; a free order is recognised by the server");
        }
        // forceOutcome is a development hook: refused up front when the deployment does not allow it, whatever the method.
        if (command.forceOutcome() != null && !command.forceOutcome().isBlank() && !allowForceOutcome) {
            throw new ForceOutcomeNotAllowedException();
        }
        // The authoritative total decides FREE; a client can neither pick FREE nor skip a nonzero amount.
        var quote = reservationPricingPort.quote(command.reservationId(), command.requesterEmail());
        if (quote.amountCents() == 0) {
            return completeFree(command.reservationId());
        }
        String method = resolveMethod(requested, command.requesterEmail());
        if (method.equals("VNPAY")) {
            if (command.forceOutcome() != null && !command.forceOutcome().isBlank()) {
                throw new ForceOutcomeNotAllowedException(); // there is no pinning a real provider's outcome
            }
            return startOnlinePayment(command, online, quote);
        }
        return processNewPaymentRequest(command, quote.amountCents());
    }

    /** Server-side method choice and authorization. Without a request the first method the caller can start is used (VNPay is primary). */
    private String resolveMethod(String requested, String email) {
        boolean vnpay = capabilities.vnpayInitiationEnabled();
        boolean mock = capabilities.mockInitiationAllowedFor(email);
        if (requested == null) {
            if (vnpay) {
                return "VNPAY";
            }
            if (mock) {
                return "MOCK";
            }
            throw new PaymentMethodUnavailableException("No payment method is enabled");
        }
        if (requested.equals("VNPAY")) {
            if (!vnpay) {
                throw new PaymentMethodUnavailableException("Online payment is not enabled");
            }
            return "VNPAY";
        }
        if (!mock) {
            throw new PaymentMethodForbiddenException("This payment method is not available to this account");
        }
        return "MOCK";
    }

    /** Still-open hosted payment: hand back an identical link so a double click or a reload goes to
     * the same page, not a second payment. */
    private PaymentRequest withFreshUrl(PaymentRequest p, OnlinePaymentPort online, CreatePaymentRequestCommand command) {
        if (online != null && p.getStatus() == PaymentStatus.PENDING && p.getPayExpiresAt() != null
                && p.getPayExpiresAt().isAfter(Instant.now())) {
            p.setPaymentUrl(online.buildPaymentUrl(p, command.clientIp()));
        }
        return p;
    }

    /** Online flow: record a PENDING payment and send the buyer to the provider. No outbox event
     * yet - the tickets stay RESERVED until a verified verdict arrives (OnlinePaymentApplicationService). */
    private PaymentRequest startOnlinePayment(CreatePaymentRequestCommand command, OnlinePaymentPort online,
                                               ReservationPricingPort.Quote quote) {
        if (online == null) {
            throw new PaymentMethodUnavailableException("Online payment is not enabled");
        }
        VnpayAmountPolicy.requireSupported(quote.amountCents()); // before any write or provider contact
        Instant now = Instant.now();
        UUID paymentRequestId = UUID.randomUUID();
        Instant expires = quote.expiresAt() != null ? quote.expiresAt() : now.plus(Duration.ofMinutes(15));
        PaymentRequest saved = paymentRequestRepositoryPort.save(PaymentRequest.builder()
                .paymentRequestId(paymentRequestId)
                .reservationId(command.reservationId())
                .amountCents(quote.amountCents())
                .status(PaymentStatus.PENDING)
                .createdAt(now)
                .provider("VNPAY")
                .txnRef(paymentRequestId.toString().replace("-", ""))
                .providerCreatedAt(com.ticketing.payment.infrastructure.vnpay.VnpayGateway.formatVnTime(now))
                .payExpiresAt(expires)
                .providerEnvironment(vnpayEnvironment())
                .reconciliationState("SCHEDULED")
                .nextQueryAt(now.plus(ReconciliationSchedule.FIRST_QUERY_DELAY))
                .build());
        saved.setPaymentUrl(online.buildPaymentUrl(saved, command.clientIp()));
        log.info("Online payment {} started for reservation {}", saved.getTxnRef(), command.reservationId());
        return saved;
    }

    private PaymentRequest processNewPaymentRequest(CreatePaymentRequestCommand command, long amountCents) {
        UUID paymentRequestId = UUID.randomUUID();
        Instant now = Instant.now();

        if (command.forceOutcome() != null && !command.forceOutcome().isBlank() && !allowForceOutcome) {
            throw new ForceOutcomeNotAllowedException();
        }
        // The amount is the authoritative quote taken by the caller, never a request field.
        boolean success = paymentGatewayPort.charge(amountCents, command.forceOutcome());
        PaymentRequest paymentRequest = PaymentRequest.builder()
                .paymentRequestId(paymentRequestId)
                .reservationId(command.reservationId())
                .amountCents(amountCents)
                .status(success ? PaymentStatus.COMPLETED : PaymentStatus.FAILED)
                .createdAt(now)
                .completedAt(now)
                .build();
        PaymentRequest saved = paymentRequestRepositoryPort.save(paymentRequest);

        if (success) {
            outboxEventPublisherPort.publish(
                    paymentRequestId.toString(),
                    "payment-completed",
                    "payment-completed",
                    new PaymentCompletedEvent(UUID.randomUUID(), paymentRequestId, command.reservationId()));
        } else {
            outboxEventPublisherPort.publish(
                    paymentRequestId.toString(),
                    "payment-failed",
                    "payment-failed",
                    new PaymentFailedEvent(UUID.randomUUID(), paymentRequestId, command.reservationId(), "declined"));
        }

        // AE-PAY-001 (MOCK): same transaction as the payment row and its outbox event, last statement. A declined mock charge is a committed
        // business fact (a FAILED payment row), so its FAILURE event is written in the same transaction too. Provider payloads do not exist here.
        audit.record(AuditFact.of("PAYMENT_CAPTURED_OR_CONFIRMED", success ? "SUCCESS" : "FAILURE", audit.currentActor(), "PAYMENT", paymentRequestId)
                .reason(success ? null : "MOCK_DECLINED")
                .after("status", saved.getStatus(), "provider", "MOCK", "amount_cents", amountCents)
                .metadata("reservation_id", command.reservationId()).build());
        log.info("Payment request {} for reservation {} -> {}", paymentRequestId, command.reservationId(), saved.getStatus());
        return saved;
    }

    /** A zero-amount order (100% coupon): completed on the spot, still through the same
     * payment-completed event so ticket issuing has exactly one trigger. */
    private PaymentRequest completeFree(UUID reservationId) {
        UUID paymentRequestId = UUID.randomUUID();
        Instant now = Instant.now();
        PaymentRequest saved = paymentRequestRepositoryPort.save(PaymentRequest.builder()
                .paymentRequestId(paymentRequestId)
                .reservationId(reservationId)
                .amountCents(0)
                .status(PaymentStatus.COMPLETED)
                .createdAt(now)
                .completedAt(now)
                .provider("FREE")
                .build());
        outboxEventPublisherPort.publish(paymentRequestId.toString(), "payment-completed", "payment-completed",
                new PaymentCompletedEvent(UUID.randomUUID(), paymentRequestId, reservationId));
        audit.record(AuditFact.success("PAYMENT_CAPTURED_OR_CONFIRMED", audit.currentActor(), "PAYMENT", paymentRequestId)
                .after("status", PaymentStatus.COMPLETED, "provider", "FREE", "amount_cents", 0L).metadata("reservation_id", reservationId).build());
        log.info("Free order for reservation {} completed without a provider", reservationId);
        return saved;
    }
}
