package com.ticketing.audit.security;

import java.util.List;
import java.util.UUID;

/** Identity's CURRENT view of the caller's account (never the token's claims). {@code userId} is the stable account id. */
public record CurrentAuthority(String status, List<String> roles, boolean emailVerified, UUID userId) {
    public boolean isActiveAdmin() {
        return "ACTIVE".equals(status) && roles != null && roles.contains("ADMIN");
    }
}
