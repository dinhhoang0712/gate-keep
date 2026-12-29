package com.ticketing.shared.web;

import com.ticketing.shared.application.port.EventAccessPort;
import com.ticketing.shared.domain.Actor;
import com.ticketing.shared.security.CurrentAuthority;
import com.ticketing.shared.security.CurrentAuthorityClient;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Controller-side entry to {@link EventAccessPort}: turns the request's JWT into an {@link Actor}. */
@Component
@RequiredArgsConstructor
public class ManagementAccess {

    private final EventAccessPort eventAccessPort;
    private final CurrentAuthorityClient currentAuthorityClient;

    public Actor actor(Jwt jwt, Authentication authentication) {
        return AuthenticatedUser.actor(jwt, authentication);
    }

    public void assertCanManage(UUID eventId, Jwt jwt, Authentication authentication) {
        eventAccessPort.assertCanManage(eventId, actor(jwt, authentication));
    }

    public boolean canManage(UUID eventId, Jwt jwt, Authentication authentication) {
        return eventAccessPort.canManage(eventId, actor(jwt, authentication));
    }

    /** Resolve current roles only when a public route is about to expose private event data. */
    public boolean canManageWithCurrentAuthority(UUID eventId, Jwt jwt) {
        if (jwt == null) {
            return false;
        }
        CurrentAuthority authority = currentAuthorityClient.resolve(jwt);
        Actor actor = new Actor(email(jwt), authority.roles().contains("ADMIN"), authority.roles().contains("ORGANIZER"));
        return eventAccessPort.canManage(eventId, actor);
    }

    private static String email(Jwt jwt) {
        return AuthenticatedUser.email(jwt);
    }
}
