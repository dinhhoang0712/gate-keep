package com.ticketing.payment.application.service;

import com.ticketing.catalog.application.port.RefundFacts;
import com.ticketing.catalog.application.port.RefundReservationUseCase;
import com.ticketing.payment.application.port.FinancialCasePort;
import com.ticketing.payment.application.port.OnlinePaymentPort;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.application.port.ProviderEventPort;
import com.ticketing.payment.application.port.ReservationPricingPort;
import com.ticketing.payment.domain.exception.PaymentNotRefundableException;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import com.ticketing.shared.application.port.TicketUsagePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * TC-RF-01 and the voluntary-refund eligibility matrix with an AUTHORITATIVE injected clock (1 ms resolution).
 * Canonical policy (docs/ba/functional/RFD.md AC-PAY-07-01, "trước start >= 24h"): a voluntary refund is allowed while
 * {@code startsAt - now >= 24 h} (the boundary is INCLUSIVE) and refused as soon as it is shorter, even by 1 ms.
 * An allowed request is recognised by the durable claim (refund_state CLAIMED); a refused one by the cut-off message and no claim.
 * No provider is involved: the provider port is a mock that is never reached.
 */
class PaymentRefundBoundaryTest {

    private static final Instant NOW = Instant.parse("2031-03-01T10:00:00Z");
    private static final Duration CUTOFF = Duration.ofHours(24);

    PaymentRequestRepositoryPort repository = mock(PaymentRequestRepositoryPort.class);
    OnlinePaymentPort provider = mock(OnlinePaymentPort.class);
    ReservationPricingPort reservations = mock(ReservationPricingPort.class);
    TicketUsagePort usage = mock(TicketUsagePort.class);
    FinancialCasePort cases = mock(FinancialCasePort.class);
    PaymentRefundApplicationService service;
    PaymentRequest payment;
    UUID ticket = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new PaymentRefundApplicationService(repository, provider, reservations, mock(RefundReservationUseCase.class),
                mock(OutboxEventPublisherPort.class), TransactionOperations.withoutTransaction(), usage, cases, mock(ProviderEventPort.class),
                Clock.fixed(NOW, ZoneOffset.UTC), new com.ticketing.support.RecordingAuditPort(), false, true);
        payment = PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(UUID.randomUUID()).provider("VNPAY")
                .providerEnvironment("VNPAY_SANDBOX").status(PaymentStatus.COMPLETED).amountCents(5_000_000L)
                .providerTxnNo("14000001").providerPaidAt("20310301090000").build();
        when(repository.findByPaymentRequestId(payment.getPaymentRequestId())).thenReturn(Optional.of(payment));
        when(repository.findByPaymentRequestIdForUpdate(payment.getPaymentRequestId())).thenReturn(Optional.of(payment));
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(usage.usageEstablishable(any())).thenReturn(true);
        when(usage.voidIfUnused(any(), anyString())).thenReturn(true);
        facts(NOW.plus(CUTOFF), false, "ISSUED");
    }

    private void facts(Instant startsAt, boolean cancelled, String... statuses) {
        List<RefundFacts.TicketFact> t = new java.util.ArrayList<>();
        for (int i = 0; i < statuses.length; i++) t.add(new RefundFacts.TicketFact(i == statuses.length - 1 ? ticket : UUID.randomUUID(), statuses[i]));
        when(reservations.refundFacts(payment.getReservationId())).thenReturn(new RefundFacts(startsAt, cancelled, t));
    }

    private void allowed() {
        // eligible -> durable claim written; the (unreached) provider leaves it awaiting confirmation
        assertThatThrownBy(() -> service.refund(payment.getPaymentRequestId(), "admin", "customer request"))
                .isInstanceOf(PaymentNotRefundableException.class).hasMessageContaining("awaiting confirmation");
        ArgumentCaptor<PaymentRequest> saved = ArgumentCaptor.forClass(PaymentRequest.class);
        verify(repository).save(saved.capture());
        org.assertj.core.api.Assertions.assertThat(saved.getValue().getRefundState()).isEqualTo("CLAIMED");
        org.assertj.core.api.Assertions.assertThat(saved.getValue().getRefundKind()).isEqualTo("VOLUNTARY");
        org.assertj.core.api.Assertions.assertThat(saved.getValue().getRefundReason()).isEqualTo("customer request");
        verify(provider, never()).refund(any(), anyString());
    }

    private void refused(String message) {
        assertThatThrownBy(() -> service.refund(payment.getPaymentRequestId(), "admin", "customer request"))
                .isInstanceOf(PaymentNotRefundableException.class).hasMessageContaining(message);
        verify(repository, never()).save(any());
        verify(usage, never()).voidIfUnused(any(), anyString());
        verify(provider, never()).refund(any(), anyString());
    }

    @Test
    void immediatelyBeforeTheCutoffTheRefundIsAllowed() {
        facts(NOW.plus(CUTOFF).plusMillis(1), false, "ISSUED");
        allowed();
    }

    @Test
    void exactlyAtTheCutoffTheRefundIsStillAllowedBecauseTheCanonicalBoundaryIsInclusive() {
        facts(NOW.plus(CUTOFF), false, "ISSUED");
        allowed();
    }

    @Test
    void oneMillisecondAfterTheCutoffTheRefundIsRefused() {
        facts(NOW.plus(CUTOFF).minusMillis(1), false, "ISSUED");
        refused("close 24 hours before");
    }

    @Test
    void aMissingReasonIsRefusedBeforeAnythingElse() {
        assertThatThrownBy(() -> service.refund(payment.getPaymentRequestId(), "admin", "  "))
                .isInstanceOf(com.ticketing.payment.domain.exception.InvalidPaymentInputException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void anUnverifiedCaptureIsRefused() {
        payment.setProviderTxnNo(null);
        refused("not been verified");
    }

    @Test
    void aPaymentThatIsNotCompletedIsRefused() {
        payment.setStatus(PaymentStatus.PENDING);
        refused("COMPLETED or REFUND_REQUIRED");
    }

    @Test
    void anOrderWithATransferredTicketIsNotVoluntarilyRefundable() {
        facts(NOW.plus(CUTOFF).plus(Duration.ofDays(5)), false, "TRANSFERRED", "ISSUED");
        refused("transferred to another account");
    }

    @Test
    void anOrderWithAnUnusableTicketIsRefused() {
        facts(NOW.plus(CUTOFF).plus(Duration.ofDays(5)), false, "VOID", "ISSUED");
        refused("not in a refundable state");
    }

    @Test
    void offlineUncertaintyRefusesTheRefundWithoutHoldingAnyTicket() {
        facts(NOW.plus(CUTOFF).plus(Duration.ofDays(5)), false, "ISSUED");
        when(usage.usageEstablishable(any())).thenReturn(false);
        refused("Offline gate admission");
    }

    @Test
    void aTicketThatAlreadyEnteredRefusesTheRefundAndLeavesNoClaim() {
        facts(NOW.plus(CUTOFF).plus(Duration.ofDays(5)), false, "ISSUED");
        when(usage.voidIfUnused(eq(ticket), anyString())).thenReturn(false);
        assertThatThrownBy(() -> service.refund(payment.getPaymentRequestId(), "admin", "customer request"))
                .isInstanceOf(PaymentNotRefundableException.class).hasMessageContaining("already used");
        verify(repository, never()).save(any());
    }

    @Test
    void anExistingActiveClaimIsReusedNotDuplicated() {
        payment.setRefundRequestId(UUID.randomUUID());
        payment.setRefundRejected(false);
        payment.setRefundState("UNCONFIRMED");
        assertThatThrownBy(() -> service.refund(payment.getPaymentRequestId(), "admin", "customer request"))
                .isInstanceOf(PaymentNotRefundableException.class);
        verify(repository, never()).save(any());
        verify(provider, never()).refund(any(), anyString());
    }

    @Test
    void theEventCancellationObligationIsNotSubjectToTheVoluntaryCutoffOrTheTransferRule() {
        facts(NOW.plusSeconds(60), true, "TRANSFERRED", "ISSUED");
        assertThatThrownBy(() -> service.refund(payment.getPaymentRequestId(), "admin", "event cancelled"))
                .isInstanceOf(PaymentNotRefundableException.class).hasMessageContaining("awaiting confirmation");
        ArgumentCaptor<PaymentRequest> saved = ArgumentCaptor.forClass(PaymentRequest.class);
        verify(repository).save(saved.capture());
        org.assertj.core.api.Assertions.assertThat(saved.getValue().getRefundKind()).isEqualTo("EVENT_CANCELLATION");
    }
}
