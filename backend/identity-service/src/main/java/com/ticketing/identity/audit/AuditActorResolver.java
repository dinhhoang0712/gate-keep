package com.ticketing.identity.audit;

import com.ticketing.identity.application.port.UserRepositoryPort;
import com.ticketing.identity.config.CurrentIdentityAuthorityFilter;
import com.ticketing.identity.domain.model.User;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Resolves the acting account for an authenticated request. The actor id is always a stable account id from trusted infrastructure, in order:
 * (1) the request-scoped current authority the Identity filter loaded from its own database, (2) the signed {@code uid} claim, (3) a database lookup
 * of the verified subject for tokens issued before {@code uid} existed. An id is never derived from an email string; when none can be
 * established the actor is recorded as UNAUTHENTICATED with a null id rather than guessed.
 */
@Component
public class AuditActorResolver {
    private final UserRepositoryPort users;

    public AuditActorResolver(UserRepositoryPort users) {
        this.users = users;
    }

    public AuditActor currentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            return AuditActor.unauthenticated();
        }
        Set<String> roles = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_")).map(a -> a.substring(5)).collect(Collectors.toSet());
        if (authentication.getDetails() instanceof CurrentIdentityAuthorityFilter.CurrentAuthorityDetails d && d.userId() != null) {
            return AuditActor.user(d.userId(), roles, "AUTHORITY");
        }
        String claim = jwt.getClaimAsString("uid");
        if (claim != null && !claim.isBlank()) {
            try {
                return AuditActor.user(UUID.fromString(claim.trim()), roles, "UID_CLAIM");
            } catch (IllegalArgumentException malformed) {
                // fall through to the verified lookup; a malformed claim is not trusted
            }
        }
        if (jwt.getSubject() != null && !jwt.getSubject().isBlank()) {
            return users.findByEmail(jwt.getSubject().trim()).map(this::fromLookup).orElseGet(AuditActor::unauthenticated);
        }
        return AuditActor.unauthenticated();
    }

    private AuditActor fromLookup(User user) {
        return AuditActor.user(user.getId(), user.getRoles(), "AUTHORITY_LOOKUP");
    }
}
