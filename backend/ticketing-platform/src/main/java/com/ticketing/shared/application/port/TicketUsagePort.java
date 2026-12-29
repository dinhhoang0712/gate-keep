package com.ticketing.shared.application.port;

import java.time.Instant;
import java.util.UUID;

/**
 * Catalog's window into check-in state, for operations that must not race a gate scan (transfer).
 * Implemented by the check-in module, which owns that state.
 */
public interface TicketUsagePort {

    /**
     * Atomically: if the ticket has never been checked in, make the gate reject it from now on and
     * return {@code true}; if it has already been scanned in, change nothing and return
     * {@code false}. Takes the same per-ticket lock the check-in insert takes, and holds it until the
     * caller's transaction ends, so a scan is either fully before this (then this returns false) or
     * fully after the caller commits (then the scan sees the ticket as voided).
     */
    boolean voidIfUnused(UUID ticketId, String reason);

    /** Read-only: whether an ACCEPTED admission exists for the ticket. Takes no lock; use voidIfUnused for a decision. */
    boolean hasAcceptedAdmission(UUID ticketId);

    /** Revoke future entries even if the ticket was already used. Holds the scan lock until commit. */
    void voidTicket(UUID ticketId, String reason, Instant changedAt);

    /** Lifts a refund hold placed with {@code voidIfUnused(id, REFUND_HOLD_REASON)} after the provider rejected the refund; other void reasons stay. */
    void releaseRefundHold(UUID ticketId);

    /**
     * Whether the server can safely say which of these tickets were used to enter (BRule-012, D-15). Offline admission is provisional and
     * queued scans may reach the server late. Device revocation, device inactivity, the end of the validity window and elapsed time do NOT
     * prove that every accepted offline scan was synchronized, so usage is not established once admission has opened for a ticket
     * and any event-scoped (offline-capable) device has ever been designated for its event. Conservative by design; the full offline
     * lifecycle (BATCH-08) is out of scope. Read-only; takes no lock.
     */
    boolean usageEstablishable(java.util.Collection<UUID> ticketIds);

    /** Operational warning only (never an eligibility criterion): a designated device silent for this long deserves attention. */
    int OFFLINE_SILENCE_WARNING_MINUTES = 15;

    String REFUND_HOLD_REASON = "refund pending";
}
