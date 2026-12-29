package com.ticketing.checkin.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public record SubmitCheckinRequest(
        /** A signed QR is a few hundred characters; the bound only stops absurd bodies (F7-11). */
        @NotBlank @Size(max = 4096) String qrPayload,
        @NotNull UUID idempotencyKey,
        @NotNull Instant clientCheckinAt
) {
}
