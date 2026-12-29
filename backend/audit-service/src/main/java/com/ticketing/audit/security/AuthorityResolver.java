package com.ticketing.audit.security;

/** Resolves the caller's current authority from Identity, uncached. */
public interface AuthorityResolver {
    /** @throws Denied the token or account is refused by Identity (401/403) @throws Unavailable Identity cannot answer (fail closed) */
    CurrentAuthority resolve(String bearerToken);

    class Denied extends RuntimeException {
        public Denied() {
            super("authority denied", null, false, false);
        }
    }

    class Unavailable extends RuntimeException {
        public Unavailable(Throwable cause) {
            super("authority unavailable", cause, false, false);
        }
    }
}
