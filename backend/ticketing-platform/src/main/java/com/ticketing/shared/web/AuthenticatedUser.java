package com.ticketing.shared.web;

import com.ticketing.catalog.domain.exception.EmailNotVerifiedException;
import com.ticketing.shared.domain.Actor;
import com.ticketing.shared.security.CurrentAuthority;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

/** Reads the caller's identity from the validated user-service JWT: {@code sub} is the account's
 * email (lower-cased here so ownership comparisons never depend on how it was typed). */
public final class AuthenticatedUser {

    private AuthenticatedUser() {
    }

    public static String email(Jwt jwt) {
        return jwt.getSubject().trim().toLowerCase();
    }

    /**
     * Stable account id: the request-scoped Identity projection first (verified current authority), else the signed {@code uid}
     * claim. Tokens issued before {@code uid} existed on a route without the projection yield empty - an id is never derived from
     * the email.
     */
    public static java.util.Optional<java.util.UUID> userId(Jwt jwt, Authentication authentication) {
        if (authentication != null && authentication.getDetails() instanceof CurrentAuthority authority && authority.userId() != null) {
            return java.util.Optional.of(authority.userId());
        }
        String claim = jwt == null ? null : jwt.getClaimAsString("uid");
        if (claim == null || claim.isBlank()) {
            return java.util.Optional.empty();
        }
        try {
            return java.util.Optional.of(java.util.UUID.fromString(claim.trim()));
        } catch (IllegalArgumentException malformed) {
            return java.util.Optional.empty();
        }
    }

    public static boolean isOrganizer(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ORGANIZER".equals(a.getAuthority()));
    }

    /** Null when the request is anonymous (public endpoints that behave differently for managers). */
    public static Actor actor(Jwt jwt, Authentication authentication) {
        if (jwt == null) {
            return null;
        }
        return new Actor(email(jwt), isAdmin(authentication), isOrganizer(authentication));
    }

    /** Uses the request-scoped Identity projection when present; the JWT claim is only a legacy fallback. */
    public static boolean emailVerified(Jwt jwt, Authentication authentication) {
        if (authentication != null && authentication.getDetails() instanceof CurrentAuthority authority) {
            return authority.emailVerified();
        }
        return Boolean.TRUE.equals(jwt.getClaim("email_verified"));
    }

    /** Buying requires a verified email unless disabled (demo/dev) - see ticketing.require-verified-email. */
    public static void requireVerifiedEmail(Jwt jwt, Authentication authentication, boolean required) {
        if (required && !emailVerified(jwt, authentication)) {
            throw new EmailNotVerifiedException();
        }
    }

    public static boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
