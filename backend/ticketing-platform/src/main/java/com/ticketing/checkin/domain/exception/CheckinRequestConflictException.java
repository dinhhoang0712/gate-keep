package com.ticketing.checkin.domain.exception;

import java.util.UUID;

/**
 * The scan identifier was already used by another device or for a different canonical request (PD-13, FR-CHK-09). A protocol
 * error, not a scan outcome: it deliberately carries no ticket or outcome of the earlier record.
 */
public class CheckinRequestConflictException extends RuntimeException {
    private final UUID idempotencyKey;

    public CheckinRequestConflictException(UUID idempotencyKey) {
        super("Scan request identifier already used with a different device or payload");
        this.idempotencyKey = idempotencyKey;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }
}
