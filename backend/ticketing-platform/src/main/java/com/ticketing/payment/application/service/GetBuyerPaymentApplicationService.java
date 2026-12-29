package com.ticketing.payment.application.service;

import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.application.port.ReservationPricingPort;
import com.ticketing.payment.domain.exception.PaymentNotFoundException;
import com.ticketing.payment.domain.model.PaymentRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Owner-only payment lookup that never depends on which provider is currently configured (D-12 / F-16). */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GetBuyerPaymentApplicationService {
    private final PaymentRequestRepositoryPort repository;
    private final ReservationPricingPort reservations;

    public PaymentRequest getByReservation(UUID reservationId, String requesterEmail) {
        reservations.assertOwnedBy(reservationId, requesterEmail);
        return repository.findByReservationId(reservationId).orElseThrow(() -> new PaymentNotFoundException(reservationId.toString()));
    }
}
