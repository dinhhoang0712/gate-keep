package com.ticketing.checkin.domain.model;

import java.util.Set;

/**
 * Offline authority lifecycle (D-B08-34). Resolution (UNRESOLVED / RECONCILED / CESSATION) is a separate attribute that is
 * UNRESOLVED in every state but CLOSED. Revocation, expiry and cessation are never proof that a ticket was unused (INV-FIN-3).
 */
public enum OfflineAuthorityState {
    GRANTED, ACTIVE, REVOKED, EXPIRED, CLOSED;

    public Set<OfflineAuthorityState> next() {
        return switch (this) {
            case GRANTED -> Set.of(ACTIVE, REVOKED, EXPIRED);
            case ACTIVE -> Set.of(REVOKED, EXPIRED);
            case REVOKED, EXPIRED -> Set.of(CLOSED);
            case CLOSED -> Set.of();
        };
    }

    public boolean canTransitionTo(OfflineAuthorityState target) {
        return next().contains(target);
    }
}
