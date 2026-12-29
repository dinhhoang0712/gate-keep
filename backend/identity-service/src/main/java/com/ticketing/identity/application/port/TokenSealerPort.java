package com.ticketing.identity.application.port;

/**
 * Seals a raw single-use e-mail token (verification / password reset) before it is written to the outbox or sent over Kafka, so the
 * plaintext token never rests in the outbox table, in a Kafka segment or in a dead-letter record. Only the notification module of
 * ticketing-platform, which holds the same key from its environment, can open it. The additional data binds the ciphertext to its
 * purpose, event id and recipient, so a sealed token cannot be replayed into a different message.
 */
public interface TokenSealerPort {
    String seal(String purpose, String eventId, String email, String rawToken);
}
