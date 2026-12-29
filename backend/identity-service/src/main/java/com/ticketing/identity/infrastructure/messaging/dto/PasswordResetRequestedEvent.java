package com.ticketing.identity.infrastructure.messaging.dto;

import java.util.UUID;

/**
 * Published to the {@code password-reset-requested} topic on a forgot-password request.
 * {@code tokenCiphertext} carries the single-use token sealed with AES-GCM (see TokenSealerPort, key {@code NOTIFICATION_TOKEN_KEY});
 * notification-service opens it just before mailing. The raw token is never put on Kafka or in the outbox, and this service itself only
 * stores its SHA-256 hash. {@code token} is always null on events produced by this version; the plaintext field remains only so older
 * in-flight events still deserialize.
 */
public record PasswordResetRequestedEvent(
        UUID eventId,
        String email,
        String fullName,
        String token,
        String tokenCiphertext
) implements OutboxEvent {
}
