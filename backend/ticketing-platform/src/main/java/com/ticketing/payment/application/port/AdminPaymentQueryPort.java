package com.ticketing.payment.application.port;

import com.ticketing.payment.domain.model.PaymentRequest;

import java.util.List;

/** Server-side search for the ADMIN payment list (filters and pagination happen in the database). */
public interface AdminPaymentQueryPort {

    record Filter(String status, String provider, String environment, String reconciliationState, String refundState, String query) {
    }

    List<PaymentRequest> search(Filter filter, int page, int size);

    long count(Filter filter);
}
