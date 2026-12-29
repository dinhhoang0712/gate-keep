package com.ticketing.catalog.web;

import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.AdjustTicketTypeQuotaUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.GetEventUseCase;
import com.ticketing.catalog.application.port.ListEventsUseCase;
import com.ticketing.catalog.application.port.ListTicketTypesForEventUseCase;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.shared.application.port.EventAccessPort;
import com.ticketing.shared.config.CorsConfig;
import com.ticketing.shared.config.SecurityConfig;
import com.ticketing.shared.domain.Actor;
import com.ticketing.shared.security.CurrentAuthority;
import com.ticketing.shared.security.CurrentAuthorityClient;
import com.ticketing.shared.web.ManagementAccess;
import com.ticketing.shared.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BATCH-02 cross-batch regression: event / ticket-type WRITE routes must be decided by Identity's CURRENT
 * authority, never by the roles baked into a previously issued JWT. The authority client here returns roles
 * that differ from the JWT claims, which the echoing {@code CurrentAuthorityTestConfiguration} cannot express.
 * The real {@link ManagementAccess} is used so the controller-side {@code assertCanManage} path is exercised.
 */
@WebMvcTest(controllers = {EventController.class, TicketTypeController.class})
@Import({com.ticketing.support.AuditWebTestConfig.class, com.ticketing.shared.config.ClockConfig.class, SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class,
        com.ticketing.shared.web.ratelimit.InMemoryRateLimiter.class, ManagementAccess.class})
class CatalogWriteStaleAuthorityTest {

    private static final String CREATE_EVENT = """
            {"name":"E","venue":"V","startsAt":"2099-01-01T10:00:00Z","endsAt":"2099-01-01T12:00:00Z"}""";
    private static final String CREATE_TYPE = """
            {"name":"T","priceCents":1000,"quota":5,"validFrom":"2099-01-01T09:00:00Z","validUntil":"2099-01-01T13:00:00Z"}""";

    @Autowired MockMvc mvc;
    @MockBean CurrentAuthorityClient authorityClient;
    @MockBean EventAccessPort eventAccess;
    @MockBean CreateEventUseCase createEvent;
    @MockBean GetEventUseCase getEvent;
    @MockBean ListEventsUseCase listEvents;
    @MockBean UpdateEventUseCase updateEvent;
    @MockBean CreateTicketTypeUseCase createTicketType;
    @MockBean AdjustTicketTypeQuotaUseCase adjustTicketTypeQuota;
    @MockBean ListTicketTypesForEventUseCase listTicketTypes;

    private static RequestPostProcessor tokenClaiming(String role) {
        return jwt().jwt(j -> j.subject("someone@example.test").claim("roles", List.of(role)))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private void assertAllWritesRejected(RequestPostProcessor token, HttpStatus expected) throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/api/event").with(token).contentType(MediaType.APPLICATION_JSON).content(CREATE_EVENT))
                .andExpect(status().is(expected.value()));
        mvc.perform(patch("/api/event/" + id).with(token).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().is(expected.value()));
        mvc.perform(post("/api/event/" + id + "/ticket-types").with(token).contentType(MediaType.APPLICATION_JSON).content(CREATE_TYPE))
                .andExpect(status().is(expected.value()));
        verifyNoInteractions(createEvent, updateEvent, createTicketType, eventAccess);
    }

    @Test
    void jwtClaimingAdminIsRejectedOnEveryWriteRouteWhenAdminWasRevoked() throws Exception {
        when(authorityClient.resolve(any())).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), true));
        assertAllWritesRejected(tokenClaiming("ADMIN"), HttpStatus.FORBIDDEN);
    }

    @Test
    void jwtClaimingOrganizerIsRejectedOnEveryWriteRouteWhenOrganizerWasRevoked() throws Exception {
        when(authorityClient.resolve(any())).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), true));
        assertAllWritesRejected(tokenClaiming("ORGANIZER"), HttpStatus.FORBIDDEN);
    }

    @Test
    void lockedAccountIsRejectedOnEveryWriteRoute() throws Exception {
        // CurrentAuthorityClient turns any non-ACTIVE Identity status into 403 before roles are considered.
        when(authorityClient.resolve(any())).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is unavailable"));
        assertAllWritesRejected(tokenClaiming("ADMIN"), HttpStatus.FORBIDDEN);
    }

    @Test
    void identityAuthorityOutageFailsClosedWith503OnEveryWriteRoute() throws Exception {
        when(authorityClient.resolve(any())).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        assertAllWritesRejected(tokenClaiming("ORGANIZER"), HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void ownershipDecisionUsesCurrentRolesNotJwtClaims() throws Exception {
        // JWT only claims USER, but Identity now says ORGANIZER: the write is allowed to reach the ownership check
        // and that check must see organizer=true, admin=false (the current authority), not the stale claim.
        UUID id = UUID.randomUUID();
        when(authorityClient.resolve(any())).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER", "ORGANIZER"), true));
        doThrow(new com.ticketing.catalog.domain.exception.EventNotFoundException(id))
                .when(eventAccess).assertCanManage(any(UUID.class), any(Actor.class));
        mvc.perform(patch("/api/event/" + id).with(tokenClaiming("USER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(updateEvent);
        ArgumentCaptor<Actor> actor = ArgumentCaptor.forClass(Actor.class);
        verify(eventAccess).assertCanManage(any(UUID.class), actor.capture());
        assertThat(actor.getValue().organizer()).isTrue();
        assertThat(actor.getValue().admin()).isFalse();
    }
}
