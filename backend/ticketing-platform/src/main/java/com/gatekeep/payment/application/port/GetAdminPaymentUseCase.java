package com.gatekeep.payment.application.port;

import com.gatekeep.payment.domain.model.PaymentRequest;
import java.util.UUID;

/** Administrative reads are exposed only through the ADMIN-protected controller. */
public interface GetAdminPaymentUseCase {
    PaymentRequest getByReservation(UUID reservationId);
    PaymentRequest getByPaymentId(UUID paymentRequestId);
}
