package com.ticketing.notification.application.port;

import com.ticketing.notification.domain.NotificationType;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Durable delivery state. Every method is a short transaction; none of them is ever open while SMTP is called. */
public interface NotificationDeliveryPort {

    record Due(UUID deliveryId, String dedupKey, NotificationType type, String recipient, UUID eventId, UUID ticketId,
               Map<String, String> payload, int attempts, Instant expiresAt) {
    }

    /** Idempotent on dedupKey. Returns true when a new row was created. Joins the caller's transaction if there is one. */
    boolean enqueue(String dedupKey, NotificationType type, String recipient, UUID eventId, UUID ticketId,
                    Map<String, String> payload, Instant expiresAt);

    /**
     * Records, without any payload, that a notification was received but must never be mailed (for example a replayed account token
     * that is already past its lifetime). Terminal SKIPPED row, idempotent on dedupKey; returns true when a new row was created.
     */
    boolean enqueueSkipped(String dedupKey, NotificationType type, String recipient, String reasonCode, String reason);

    /**
     * Leases up to {@code limit} due rows (SKIP LOCKED) and counts the attempt. A crashed worker's lease simply expires.
     * The send quota is enforced HERE, under a database-wide advisory lock, counting messages already SENT plus those currently
     * leased by any instance, so several workers or application instances can never lease more than the provider allows.
     */
    List<Due> claimDue(int limit, int leaseSeconds, int dailyLimit, int monthlyLimit);

    /** Messages that may still be leased under the daily and 30-day limits (advisory; {@link #claimDue} is the authority). */
    long quotaRoom(int dailyLimit, int monthlyLimit);

    void markSent(UUID id, int attempt);

    void markRetry(UUID id, int attempt, Instant nextAttemptAt, String errorCode, String error);

    /** Terminal: FAILED, UNKNOWN or SKIPPED. Clears the payload. */
    void markTerminal(UUID id, int attempt, String status, String errorCode, String error);
}
