package com.ticketing.identity.domain.exception;

import java.util.UUID;

public class AccountLockedException extends RuntimeException {
    private final UUID userId;
    private final boolean alreadyAudited;

    public AccountLockedException(String message) {
        this(message, null, false);
    }

    /** @param userId the account the refusal concerns (resolved by the server, never trusted from the caller); alreadyAudited: the refusing code path already wrote its audit event */
    public AccountLockedException(String message, UUID userId, boolean alreadyAudited) {
        super(message);
        this.userId = userId;
        this.alreadyAudited = alreadyAudited;
    }

    public UUID getUserId() {
        return userId;
    }

    public boolean isAlreadyAudited() {
        return alreadyAudited;
    }
}
