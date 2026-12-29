package com.ticketing.identity.domain.exception;

/**
 * A refresh token that is unknown, expired, revoked or already rotated. Unlike a one-time
 * verification/reset link (400), a dead refresh token means the caller's session is no longer
 * authenticated, so it is reported as 401 (AC-IDN-03-02).
 */
public class InvalidRefreshTokenException extends InvalidTokenException {
    public InvalidRefreshTokenException(String message) {
        super(message);
    }
}
