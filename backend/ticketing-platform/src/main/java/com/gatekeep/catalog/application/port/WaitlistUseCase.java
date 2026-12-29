package com.gatekeep.catalog.application.port;

import com.gatekeep.catalog.domain.model.WaitlistEntry;

import java.util.List;
import java.util.UUID;

public interface WaitlistUseCase {

    record JoinWaitlistCommand(String ownerEmail, UUID ticketTypeId, int quantity, String holderName, String holderEmail) {
    }

    /** @throws com.gatekeep.catalog.domain.exception.WaitlistException not sold out for that quantity,
     *         already in line, too many lists, or the event is closed */
    WaitlistEntry join(JoinWaitlistCommand command);

    List<WaitlistEntry> listMine(String ownerEmail);

    /** {@link #listMine} plus the event name and the real offer deadline (additive fields of GET /api/my/waitlist). */
    List<WaitlistRepositoryPort.WaitlistEntryDetail> listMineWithDetails(String ownerEmail);

    /** Leaves the line; if an offer was already made, its reservation is released too.
     * @throws com.gatekeep.catalog.domain.exception.WaitlistEntryNotFoundException not the caller's entry */
    WaitlistEntry leave(UUID entryId, String ownerEmail);
}
