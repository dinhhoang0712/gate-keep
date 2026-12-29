package com.ticketing.shared.security;

import java.util.List;

/** {@code userId} is the stable account id from Identity (null only when talking to an Identity that predates it). */
public record CurrentAuthority(String status, List<String> roles, boolean emailVerified, java.util.UUID userId) {

    public CurrentAuthority(String status, List<String> roles, boolean emailVerified) {
        this(status, roles, emailVerified, null);
    }
}
