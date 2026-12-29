package com.ticketing.identity.domain.exception;

import java.util.UUID;

public class TooManyRequestsException extends RuntimeException {
    private final long retryAfterSeconds;
    private final UUID userId;
    private final boolean alreadyAudited;

    public TooManyRequestsException(String message, long retryAfterSeconds) {
        this(message, retryAfterSeconds, null, false);
    }

    public TooManyRequestsException(String message, long retryAfterSeconds, UUID userId, boolean alreadyAudited) {
        super(message);
        this.retryAfterSeconds = retryAfterSeconds;
        this.userId = userId;
        this.alreadyAudited = alreadyAudited;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    public UUID getUserId() {
        return userId;
    }

    public boolean isAlreadyAudited() {
        return alreadyAudited;
    }
}
