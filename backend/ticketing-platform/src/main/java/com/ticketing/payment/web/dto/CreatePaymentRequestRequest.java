package com.ticketing.payment.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.UUID;

public record CreatePaymentRequestRequest(
        @NotNull UUID reservationId,
        /** "COMPLETED"/"FAILED" to pin the outcome (demo/test hook); omit for the configured
         * random success rate. */
        String forceOutcome,
        /** Optional "VNPAY" or "MOCK". The server validates it for the caller; omit to take the server default. FREE is never client-selected. */
        @Pattern(regexp = "VNPAY|MOCK", message = "method must be VNPAY or MOCK") String method
) {
}
