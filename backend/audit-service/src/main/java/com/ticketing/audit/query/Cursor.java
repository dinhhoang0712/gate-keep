package com.ticketing.audit.query;

import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/** Opaque keyset position over (occurredAt, eventId). It carries no authority: a forged cursor can only move the window, never widen access. */
public record Cursor(Instant at, UUID eventId) {
    public String encode() {
        return Base64.getUrlEncoder().withoutPadding().encodeToString((at + "|" + eventId).getBytes(StandardCharsets.UTF_8));
    }

    public static Cursor decode(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            if (s.length() > 200) {
                throw new IllegalArgumentException();
            }
            String[] p = new String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8).split("\\|");
            if (p.length != 2) {
                throw new IllegalArgumentException();
            }
            return new Cursor(Instant.parse(p[0]), UUID.fromString(p[1]));
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
        }
    }
}
