package com.ticketing.notification.application.port;

/** Opens (and, for legacy plaintext events, seals) verification/reset tokens. See identity's TokenSealerPort for the format and rationale. */
public interface TokenSealerPort {
    String seal(String purpose, String eventId, String email, String rawToken);

    /** @throws IllegalArgumentException when the value is not a valid sealed token for exactly this purpose, event and recipient */
    String open(String purpose, String eventId, String email, String sealed);
}
