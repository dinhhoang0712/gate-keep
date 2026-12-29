package com.ticketing.shared.application.port;

import com.ticketing.shared.domain.AuditActor;
import com.ticketing.shared.domain.AuditFact;

import java.util.UUID;

/**
 * Application-facing audit port (doc 14: the ledger lives in shared infrastructure, modules call this port from their own application
 * services). Two recording modes, deliberately different:
 * <ul>
 *   <li>{@link #record} / {@link #recordOnce}: the SUCCESS path. They JOIN the caller's business transaction and fail when there is none,
 *       so the audit row commits or rolls back with the business change; a rolled-back action can never leave a success event. Call them as
 *       the LAST statement of the transaction so the lock order of the business code is unchanged.</li>
 *   <li>{@link #recordDurably} / {@link #recordOnceDurably}: DENIED / FAILURE facts, after the business transaction has ended. They refuse to
 *       run while a transaction is active so they can never hold a second connection while the caller holds one.</li>
 * </ul>
 * The {@code Once} variants take a deterministic id ({@link com.ticketing.shared.domain.AuditIds}); a repeat is a silent no-op and returns false.
 */
public interface AuditPort {

    /** The acting principal of the current thread: an authenticated user, else UNAUTHENTICATED on a request thread, else SYSTEM (job, consumer). */
    AuditActor currentActor();

    UUID record(AuditFact fact);

    boolean recordOnce(UUID eventId, AuditFact fact);

    UUID recordDurably(AuditFact fact);

    boolean recordOnceDurably(UUID eventId, AuditFact fact);
}
