package com.ticketing.payment.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The reason is mandatory (breaking change, D-06): trimmed, non-blank, at most 500 characters. */
public record RefundPaymentRequest(@NotBlank @Size(max = 500) String reason) {
}
