package com.ticketing.payment.infrastructure.catalog;

import com.ticketing.catalog.application.port.GetReservationPaymentUseCase;
import com.ticketing.catalog.application.port.ReservationPayment;
import com.ticketing.payment.application.port.ReservationPricingPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class CatalogReservationPricingAdapter implements ReservationPricingPort {

    private final GetReservationPaymentUseCase getReservationPaymentUseCase;

    @Override
    public Quote quote(UUID reservationId, String requesterEmail) {
        ReservationPayment p = getReservationPaymentUseCase.getPayableReservation(reservationId, requesterEmail);
        return new Quote(p.amountCents(), p.expiresAt());
    }

    @Override
    public void assertOwnedBy(UUID reservationId, String requesterEmail) {
        getReservationPaymentUseCase.assertReservationOwnedBy(reservationId, requesterEmail);
    }

    @Override
    public boolean isStillHeld(UUID reservationId) {
        return getReservationPaymentUseCase.isPayable(reservationId);
    }

    @Override
    public void lockReservation(UUID reservationId) {
        getReservationPaymentUseCase.lockReservation(reservationId);
    }

    @Override
    public void lockReservationForNewPayment(UUID reservationId) {
        getReservationPaymentUseCase.lockReservationForNewPayment(reservationId);
    }

    @Override
    public void lockReservationForUsageDecision(UUID reservationId) {
        getReservationPaymentUseCase.lockReservationForUsageDecision(reservationId);
    }

    @Override
    public com.ticketing.catalog.application.port.RefundFacts refundFacts(UUID reservationId) {
        return getReservationPaymentUseCase.refundFacts(reservationId);
    }
}
