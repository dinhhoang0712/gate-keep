package com.ticketing.catalog.application.port;

/**
 * Transaction-scoped locking helpers for reservation flows (BATCH-04). Both calls act on the caller's current
 * transaction and release automatically at commit/rollback.
 */
public interface ReservationLockPort {

    /**
     * Lock "A" of the hierarchy (L0 waitlist entry -> A account -> G event gate -> L1 event -> ...): serialises every
     * path that can raise the account's RESERVED ticket count, so the account cap cannot be raced past. Must be taken
     * before the Event Admission Gate and never after an Event/Reservation/TicketType lock.
     *
     * @param normalizedOwnerEmail trimmed, lower-cased account email
     */
    void lockAccount(String normalizedOwnerEmail);

    /** Bounds how long this transaction waits for any lock ({@code SET LOCAL lock_timeout}); 0 disables it. */
    void applyLockTimeout();
}
