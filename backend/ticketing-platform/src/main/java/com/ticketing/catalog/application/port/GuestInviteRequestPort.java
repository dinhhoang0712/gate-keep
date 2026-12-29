package com.ticketing.catalog.application.port;

import java.util.List;
import java.util.UUID;

/** Idempotency ledger of guest invitations. Must be called inside the invite transaction. */
public interface GuestInviteRequestPort {
    enum Outcome { NEW, REPLAY, CONFLICT }

    record Claim(Outcome outcome, List<UUID> ticketIds) {
    }

    /** Claims (eventId, key). NEW: proceed. REPLAY: same body already served, return ticketIds. CONFLICT: key used with a different body. */
    Claim claim(UUID eventId, String key, String fingerprint, String actor);

    void complete(UUID eventId, String key, List<UUID> ticketIds);
}
