package com.ticketing.payment.application.service;

import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.PaymentGatewayPort;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.application.port.ReservationPricingPort;
import com.ticketing.payment.domain.exception.ForceOutcomeNotAllowedException;
import com.ticketing.catalog.domain.exception.ReservationNotPayableException;
import com.ticketing.payment.domain.event.PaymentCompletedEvent;
import com.ticketing.payment.domain.event.PaymentFailedEvent;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.shared.application.port.OutboxEventPublisherPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CreatePaymentRequestApplicationServiceTest {

    @Mock
    private PaymentRequestRepositoryPort paymentRequestRepositoryPort;
    @Mock
    private PaymentGatewayPort paymentGatewayPort;
    @Mock
    private OutboxEventPublisherPort outboxEventPublisherPort;
    @Mock
    private ReservationPricingPort reservationPricingPort;
    @Mock
    private org.springframework.beans.factory.ObjectProvider<com.ticketing.payment.application.port.OnlinePaymentPort> onlinePaymentProvider;

    private CreatePaymentRequestApplicationService service;

    private static final String BUYER = "buyer@example.com";
    private final UUID reservationId = UUID.randomUUID();

    private static PaymentCapabilities capabilities() {
        PaymentCapabilities c = org.mockito.Mockito.mock(PaymentCapabilities.class);
        org.mockito.Mockito.lenient().when(c.mockInitiationAllowedFor(any())).thenReturn(true);
        org.mockito.Mockito.lenient().when(c.vnpayInitiationEnabled()).thenReturn(false);
        org.mockito.Mockito.lenient().when(c.vnpayEnvironment()).thenReturn("VNPAY_SANDBOX");
        return c;
    }

    @BeforeEach
    void setUp() {
        service = new CreatePaymentRequestApplicationService(
                paymentRequestRepositoryPort, paymentGatewayPort, outboxEventPublisherPort, reservationPricingPort, onlinePaymentProvider, capabilities(), new com.ticketing.support.RecordingAuditPort());
        ReflectionTestUtils.setField(service, "allowForceOutcome", true);
    }

    @Test
    void chargeSucceedsCreatesCompletedRequestAndPublishesPaymentCompleted() {
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());
        when(reservationPricingPort.quote(reservationId, BUYER)).thenReturn(new ReservationPricingPort.Quote(5000L, null));
        when(paymentGatewayPort.charge(anyLong(), any())).thenReturn(true);
        when(paymentRequestRepositoryPort.save(any(PaymentRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        PaymentRequest result = service.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null));

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(result.getAmountCents()).isEqualTo(5000L); // the server's price, not anything the caller sent
        assertThat(result.getReservationId()).isEqualTo(reservationId);
        assertThat(result.getCompletedAt()).isNotNull();

        verify(outboxEventPublisherPort).publish(any(), eq("payment-completed"), eq("payment-completed"), any(PaymentCompletedEvent.class));
        verify(outboxEventPublisherPort, never()).publish(any(), eq("payment-failed"), any(), any());
    }

    @Test
    void chargeFailsCreatesFailedRequestAndPublishesPaymentFailed() {
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());
        when(reservationPricingPort.quote(reservationId, BUYER)).thenReturn(new ReservationPricingPort.Quote(5000L, null));
        when(paymentGatewayPort.charge(anyLong(), any())).thenReturn(false);
        when(paymentRequestRepositoryPort.save(any(PaymentRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        PaymentRequest result = service.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, "FAILED"));

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.FAILED);

        ArgumentCaptor<PaymentFailedEvent> captor = ArgumentCaptor.forClass(PaymentFailedEvent.class);
        verify(outboxEventPublisherPort).publish(any(), eq("payment-failed"), eq("payment-failed"), captor.capture());
        assertThat(captor.getValue().reservationId()).isEqualTo(reservationId);
    }

    @Test
    void repeatedRequestForSameReservationReturnsExistingOutcomeWithoutChargingAgain() {
        PaymentRequest existing = PaymentRequest.builder()
                .paymentRequestId(UUID.randomUUID())
                .reservationId(reservationId)
                .amountCents(5000)
                .status(PaymentStatus.COMPLETED)
                .build();
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.of(existing));

        PaymentRequest result = service.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null));

        assertThat(result).isSameAs(existing);
        verify(paymentGatewayPort, never()).charge(anyLong(), any());
        verify(outboxEventPublisherPort, never()).publish(any(), any(), any(), any());
    }

    @Test
    void rejectsAnUnpayableReservationBeforeChargingAnything() {
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());
        when(reservationPricingPort.quote(reservationId, BUYER))
                .thenThrow(new ReservationNotPayableException(reservationId, "the reservation has expired"));

        assertThatThrownBy(() -> service.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null)))
                .isInstanceOf(ReservationNotPayableException.class);

        verify(paymentGatewayPort, never()).charge(anyLong(), any());
        verify(outboxEventPublisherPort, never()).publish(any(), any(), any(), any());
    }

    @Test
    void refusesForceOutcomeWhenTheDemoHookIsDisabled() {
        ReflectionTestUtils.setField(service, "allowForceOutcome", false);
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, "COMPLETED")))
                .isInstanceOf(ForceOutcomeNotAllowedException.class);

        verify(paymentGatewayPort, never()).charge(anyLong(), any());
    }

    @Test
    void someoneElsesReservationIsRejectedEvenWhenAPaymentAlreadyExists() {
        org.mockito.Mockito.doThrow(new com.ticketing.catalog.domain.exception.ReservationNotFoundException(reservationId))
                .when(reservationPricingPort).assertOwnedBy(reservationId, "attacker@example.com");

        assertThatThrownBy(() -> service.createPaymentRequest(new CreatePaymentRequestCommand("attacker@example.com", reservationId, null)))
                .isInstanceOf(com.ticketing.catalog.domain.exception.ReservationNotFoundException.class);

        verify(paymentRequestRepositoryPort, never()).findByReservationId(any()); // the stored result is never even looked up
        verify(paymentGatewayPort, never()).charge(anyLong(), any());
    }

    @Test
    void unverifiedOwnerCannotStartANewPaymentAndNothingIsChargedSavedOrPublished() {
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createPaymentRequest(
                new CreatePaymentRequestCommand(BUYER, reservationId, null, null, false)))
                .isInstanceOf(com.ticketing.payment.domain.exception.PaymentEmailNotVerifiedException.class);

        verify(reservationPricingPort).assertOwnedBy(reservationId, BUYER);      // ownership is still checked first
        verify(reservationPricingPort, never()).quote(any(), any());
        verify(paymentGatewayPort, never()).charge(anyLong(), any());
        verify(paymentRequestRepositoryPort, never()).save(any());
        verify(outboxEventPublisherPort, never()).publish(any(), any(), any(), any());
    }

    @Test
    void unverifiedOwnerStillRecoversTheirExistingPaymentWithoutAnyNewCharge() {
        PaymentRequest existing = PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(reservationId)
                .amountCents(5000).status(PaymentStatus.COMPLETED).build();
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.of(existing));

        PaymentRequest result = service.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null, null, false));

        assertThat(result).isSameAs(existing);
        verify(paymentGatewayPort, never()).charge(anyLong(), any());
        verify(paymentRequestRepositoryPort, never()).save(any());
    }

    @Test
    void ownershipFailureWinsOverVerificationFailure() {
        org.mockito.Mockito.doThrow(new ReservationNotPayableException(reservationId, "not owner"))
                .when(reservationPricingPort).assertOwnedBy(reservationId, BUYER);

        assertThatThrownBy(() -> service.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null, null, false)))
                .isInstanceOf(ReservationNotPayableException.class);
        verify(paymentRequestRepositoryPort, never()).findByReservationId(any());
    }

    @Test
    void verifiedOwnerStillStartsAnEligibleNewMockPayment() {
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());
        when(reservationPricingPort.quote(reservationId, BUYER)).thenReturn(new ReservationPricingPort.Quote(5000L, null));
        when(paymentGatewayPort.charge(anyLong(), any())).thenReturn(true);
        when(paymentRequestRepositoryPort.save(any(PaymentRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null, null, true)).getStatus())
                .isEqualTo(PaymentStatus.COMPLETED);
    }

    // ---- D-11: server-controlled method selection ----

    private PaymentCapabilities caps(boolean vnpayInitiation, boolean mockAllowed) {
        PaymentCapabilities c = org.mockito.Mockito.mock(PaymentCapabilities.class);
        org.mockito.Mockito.lenient().when(c.mockInitiationAllowedFor(any())).thenReturn(mockAllowed);
        org.mockito.Mockito.lenient().when(c.vnpayInitiationEnabled()).thenReturn(vnpayInitiation);
        org.mockito.Mockito.lenient().when(c.vnpayEnvironment()).thenReturn("VNPAY_SANDBOX");
        return c;
    }

    private CreatePaymentRequestApplicationService serviceWith(PaymentCapabilities c) {
        var s = new CreatePaymentRequestApplicationService(paymentRequestRepositoryPort, paymentGatewayPort, outboxEventPublisherPort,
                reservationPricingPort, onlinePaymentProvider, c, new com.ticketing.support.RecordingAuditPort());
        ReflectionTestUtils.setField(s, "allowForceOutcome", true);
        return s;
    }

    @Test
    void mockRequestedByAnAccountThatIsNotAuthorizedIsForbiddenAndNothingIsChargedOrSaved() {
        var s = serviceWith(caps(true, false));
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());
        when(reservationPricingPort.quote(reservationId, BUYER)).thenReturn(new ReservationPricingPort.Quote(5000L, null));
        assertThatThrownBy(() -> s.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null, null, true, "MOCK")))
                .isInstanceOf(com.ticketing.payment.domain.exception.PaymentMethodForbiddenException.class);
        verify(paymentGatewayPort, never()).charge(anyLong(), any());
        verify(paymentRequestRepositoryPort, never()).save(any());
    }

    @Test
    void forceOutcomeWithoutAnAuthorizedMockPathIsNeverApplied() {
        var s = serviceWith(caps(true, false));
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());
        when(reservationPricingPort.quote(reservationId, BUYER)).thenReturn(new ReservationPricingPort.Quote(5000L, null));
        assertThatThrownBy(() -> s.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, "COMPLETED", null, true, null)))
                .isInstanceOf(ForceOutcomeNotAllowedException.class);
        verify(paymentGatewayPort, never()).charge(anyLong(), any());
    }

    @Test
    void aClientCannotSelectFreeAndANonzeroTotalIsNeverWaivedByTheMethodField() {
        var s = serviceWith(caps(false, true));
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> s.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null, null, true, "FREE")))
                .isInstanceOf(com.ticketing.payment.domain.exception.InvalidPaymentInputException.class);
        verify(paymentRequestRepositoryPort, never()).save(any());
    }

    @Test
    void aZeroTotalIsCompletedAsFreeWithoutAnyMethodBeingEnabled() {
        var s = serviceWith(caps(false, false));
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());
        when(reservationPricingPort.quote(reservationId, BUYER)).thenReturn(new ReservationPricingPort.Quote(0L, null));
        when(paymentRequestRepositoryPort.save(any(PaymentRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        PaymentRequest result = s.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null, null, true, "VNPAY"));
        assertThat(result.getProvider()).isEqualTo("FREE");
        assertThat(result.getAmountCents()).isZero();
        assertThat(result.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
    }

    @Test
    void vnpayRequestedWhileInitiationIsDisabledIsUnavailable() {
        var s = serviceWith(caps(false, true));
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());
        when(reservationPricingPort.quote(reservationId, BUYER)).thenReturn(new ReservationPricingPort.Quote(5000L, null));
        assertThatThrownBy(() -> s.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null, null, true, "VNPAY")))
                .isInstanceOf(com.ticketing.payment.domain.exception.PaymentMethodUnavailableException.class);
    }

    @Test
    void replayNamingAnotherMethodIsAConflictAndLeavesTheExistingPaymentUntouched() {
        var s = serviceWith(caps(true, true));
        PaymentRequest existing = PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(reservationId)
                .amountCents(5000).status(PaymentStatus.COMPLETED).provider("MOCK").build();
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.of(existing));
        assertThatThrownBy(() -> s.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null, null, true, "VNPAY")))
                .isInstanceOf(com.ticketing.payment.domain.exception.PaymentMethodConflictException.class);
        assertThat(s.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null, null, true, "MOCK"))).isSameAs(existing);
        assertThat(s.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null))).isSameAs(existing);
        verify(paymentRequestRepositoryPort, never()).save(any());
    }

    @Test
    void vnpayRefusesAFractionalOrOversizedTotalBeforeAnyWriteWhileMockIsNotRestricted() {
        var online = org.mockito.Mockito.mock(com.ticketing.payment.application.port.OnlinePaymentPort.class);
        when(onlinePaymentProvider.getIfAvailable()).thenReturn(online);
        var vnpay = serviceWith(caps(true, true));
        when(paymentRequestRepositoryPort.findByReservationId(reservationId)).thenReturn(Optional.empty());
        for (long total : new long[]{5_000_050L, 1_000_000_000_000L}) {
            when(reservationPricingPort.quote(reservationId, BUYER)).thenReturn(new ReservationPricingPort.Quote(total, null));
            assertThatThrownBy(() -> vnpay.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null, null, true, "VNPAY")))
                    .isInstanceOf(com.ticketing.payment.domain.exception.VnpayAmountNotSupportedException.class);
        }
        verify(paymentRequestRepositoryPort, never()).save(any());
        verify(online, never()).buildPaymentUrl(any(), any());

        when(reservationPricingPort.quote(reservationId, BUYER)).thenReturn(new ReservationPricingPort.Quote(5_000_050L, null));
        when(paymentGatewayPort.charge(anyLong(), any())).thenReturn(true);
        when(paymentRequestRepositoryPort.save(any(PaymentRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        assertThat(vnpay.createPaymentRequest(new CreatePaymentRequestCommand(BUYER, reservationId, null, null, true, "MOCK")).getAmountCents())
                .isEqualTo(5_000_050L);
    }
}
