package com.ticketing.shared.infrastructure.audit;

import com.ticketing.shared.domain.AuditActor;
import com.ticketing.shared.security.CurrentAuthority;
import com.ticketing.shared.web.AuthenticatedUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Resolves the acting principal from trusted infrastructure only. A human actor's id is, in order: the request-scoped current-authority
 * projection that the {@code CurrentAuthorityFilter} loaded from Identity (this is also what resolves legacy tokens issued before the
 * {@code uid} claim existed), then the signed {@code uid} claim. It is never derived from an email address, a request body or a header;
 * when neither is available the actor is still a USER (the JWT was verified) but with a null id, never a guessed one.
 * Roles come from the same server-side resolution. With no authentication the actor is UNAUTHENTICATED on a request thread and SYSTEM
 * on a scheduler or consumer thread.
 */
@Component
public class AuditActorResolver {

    public AuditActor currentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated() && authentication.getPrincipal() instanceof Jwt jwt) {
            Set<String> roles = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                    .filter(a -> a.startsWith("ROLE_")).map(a -> a.substring(5)).collect(Collectors.toSet());
            boolean fromAuthority = authentication.getDetails() instanceof CurrentAuthority c && c.userId() != null;
            var id = AuthenticatedUser.userId(jwt, authentication);
            return AuditActor.user(id.orElse(null), roles, id.isEmpty() ? "UNAVAILABLE" : fromAuthority ? "AUTHORITY" : "UID_CLAIM");
        }
        return RequestContextHolder.getRequestAttributes() != null ? AuditActor.unauthenticated() : AuditActor.system();
    }
}
