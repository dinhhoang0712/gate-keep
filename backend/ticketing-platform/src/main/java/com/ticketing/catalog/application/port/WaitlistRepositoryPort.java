package com.ticketing.catalog.application.port;

import com.ticketing.catalog.domain.model.WaitlistEntry;
import com.ticketing.catalog.domain.model.WaitlistStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WaitlistRepositoryPort {
    WaitlistEntry save(WaitlistEntry entry);

    Optional<WaitlistEntry> findByEntryId(UUID entryId);

    /** Row-locked, skipping rows another instance is already working on. */
    Optional<WaitlistEntry> findByEntryIdForUpdateSkipLocked(UUID entryId);

    /** Blocking row lock (L0). Used first by leave so it follows the same order as promotion. */
    Optional<WaitlistEntry> findByEntryIdForUpdate(UUID entryId);

    Optional<WaitlistEntry> findActive(UUID ticketTypeId, String ownerEmail);

    long countActiveByOwner(String ownerEmail);

    /** Total units asked for by everyone still WAITING on this ticket type. */
    long sumWaitingQuantity(UUID ticketTypeId);

    /** Like {@link #sumWaitingQuantity} but only entries small enough to be served from {@code maxUnits} -
     * the ones the waitlist could actually take quota for right now. */
    long sumWaitingQuantityFitting(UUID ticketTypeId, int maxUnits);

    /** WAITING entries of one ticket type, oldest first. */
    List<WaitlistEntry> findWaiting(UUID ticketTypeId);

    List<UUID> findTicketTypeIdsWithWaiting();

    List<WaitlistEntry> findByStatus(WaitlistStatus status);

    /** Ids only: no entity enters the persistence context before its row lock is taken. */
    List<UUID> findEntryIdsByStatus(WaitlistStatus status);

    List<WaitlistEntry> findByOwner(String ownerEmail, int limit);

    /** An owner's entry with what the "my waiting list" screen needs, read in ONE query (no per-entry lookups). */
    record WaitlistEntryDetail(WaitlistEntry entry, String eventName, java.time.Instant offerExpiresAt) {
    }

    /** Same order and limit as {@link #findByOwner}; {@code offerExpiresAt} is the real hold deadline, only while the entry is OFFERED and its hold is still RESERVED. */
    List<WaitlistEntryDetail> findDetailsByOwner(String ownerEmail, int limit);
}
