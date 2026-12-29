package com.ticketing.shared.web.error;

import org.springframework.http.HttpStatus;

import java.time.Instant;

/**
 * Structured error body returned by {@link GlobalExceptionHandler}. {@code code} is an additive, stable,
 * machine-readable reason (null for errors that have none); clients must branch on it, never on {@code message}.
 */
public record ErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String message,
        String code
) {
    public static ErrorResponse of(HttpStatus status, String message) {
        return new ErrorResponse(Instant.now(), status.value(), status.getReasonPhrase(), message, null);
    }

    public static ErrorResponse of(HttpStatus status, String message, String code) {
        return new ErrorResponse(Instant.now(), status.value(), status.getReasonPhrase(), message, code);
    }
}
