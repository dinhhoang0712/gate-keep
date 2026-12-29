package com.ticketing.catalog.web;

import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.AdjustTicketTypeQuotaUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.GetEventUseCase;
import com.ticketing.catalog.application.port.ListEventsUseCase;
import com.ticketing.catalog.application.port.ListTicketTypesForEventUseCase;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.shared.application.port.EventAccessPort;
import com.ticketing.shared.config.CorsConfig;
import com.ticketing.shared.config.SecurityConfig;
import com.ticketing.shared.security.CurrentAuthority;
import com.ticketing.shared.security.CurrentAuthorityClient;
import com.ticketing.shared.security.CurrentAuthorityFilter;
import com.ticketing.shared.web.ManagementAccess;
import com.ticketing.shared.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TC-AUTH-05 (route drift between SecurityConfig and CurrentAuthorityFilter), TC-AUTH-06 (management routes with a revoked,
 * LOCKED or unreachable-Identity account) and TC-AUTH-07 / U-14 (public event reads while Identity is down).
 */
@WebMvcTest(controllers = {EventController.class, TicketTypeController.class, EventImageController.class})
@Import({com.ticketing.support.AuditWebTestConfig.class, com.ticketing.shared.config.ClockConfig.class, SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class, ManagementAccess.class,
        com.ticketing.shared.web.ratelimit.InMemoryRateLimiter.class})
class EventAuthorityRoutesTest {

    @Autowired MockMvc mvc;
    @MockBean CurrentAuthorityClient authorityClient;
    @MockBean CreateEventUseCase createEvent;
    @MockBean GetEventUseCase getEvent;
    @MockBean ListEventsUseCase listEvents;
    @MockBean UpdateEventUseCase updateEvent;
    @MockBean CreateTicketTypeUseCase createTicketType;
    @MockBean AdjustTicketTypeQuotaUseCase adjustTicketTypeQuota;
    @MockBean ListTicketTypesForEventUseCase listTicketTypes;
    @MockBean EventAccessPort eventAccess;
    @MockBean com.ticketing.catalog.application.service.EventImageService images;

    private final UUID eventId = UUID.randomUUID();

    private static RequestPostProcessor token(String role) {
        return jwt().jwt(j -> j.subject("someone@x.com").claim("roles", List.of(role)))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private Event event(EventStatus status) {
        return Event.builder().eventId(eventId).name("E").status(status).startsAt(Instant.now().plusSeconds(3600))
                .endsAt(Instant.now().plusSeconds(7200)).build();
    }

    // ---------------------------------------------------------------- TC-AUTH-05

    /** Every role-bearing route in SecurityConfig must be covered by the filter's protected routes. */
    @Test
    void everyRoleBearingSecurityConfigRouteIsCoveredByTheCurrentAuthorityFilter() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/ticketing/shared/config/SecurityConfig.java"));
        Pattern rule = Pattern.compile("\\.requestMatchers\\((?:HttpMethod\\.(\\w+),\\s*)?\"([^\"]+)\"\\)\\.(hasRole|hasAnyRole|authenticated)");
        Matcher m = rule.matcher(source);
        CurrentAuthorityFilter filter = new CurrentAuthorityFilter(authorityClient, new com.fasterxml.jackson.databind.ObjectMapper());
        var shouldNotFilter = CurrentAuthorityFilter.class.getDeclaredMethod("shouldNotFilter", jakarta.servlet.http.HttpServletRequest.class);
        shouldNotFilter.setAccessible(true);
        List<String> uncovered = new ArrayList<>();
        int checked = 0;
        while (m.find()) {
            String method = m.group(1) == null ? "POST" : m.group(1);
            String uri = m.group(2).replace("/**", "/x/y").replace("*", "x");
            var request = new MockHttpServletRequest(method, uri);
            request.setServletPath(uri);
            boolean skipped = (boolean) shouldNotFilter.invoke(filter, request);
            checked++;
            if (skipped) uncovered.add(method + " " + m.group(2));
        }
        assertThat(checked).as("role-bearing routes found in SecurityConfig").isGreaterThanOrEqualTo(20);
        assertThat(uncovered).as("routes needing a role that bypass the current-authority lookup").isEmpty();
    }

    // ---------------------------------------------------------------- TC-AUTH-06

    private void assertManageRoutes(RequestPostProcessor who, HttpStatus expected) throws Exception {
        mvc.perform(get("/api/manage/events").with(who)).andExpect(status().is(expected.value()));
        mvc.perform(multipart("/api/manage/event-images").file("file", new byte[]{1}).with(who)).andExpect(status().is(expected.value()));
    }

    @Test
    void aRevokedOrganizerOrAdminCannotUseTheManagementRoutes() throws Exception {
        when(authorityClient.resolve(any())).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), true));
        assertManageRoutes(token("ORGANIZER"), HttpStatus.FORBIDDEN);
        assertManageRoutes(token("ADMIN"), HttpStatus.FORBIDDEN);
    }

    @Test
    void aLockedAccountCannotUseTheManagementRoutes() throws Exception {
        when(authorityClient.resolve(any())).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is unavailable"));
        assertManageRoutes(token("ADMIN"), HttpStatus.FORBIDDEN);
    }

    @Test
    void managementRoutesFailClosedWhenIdentityIsUnavailable() throws Exception {
        when(authorityClient.resolve(any())).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        assertManageRoutes(token("ORGANIZER"), HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void anonymousCallersAreRejectedOnTheManagementRoutes() throws Exception {
        mvc.perform(get("/api/manage/events")).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/manage/event-images").file("file", new byte[]{1})).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- TC-AUTH-07 / U-14

    @Test
    void aPublishedEventStaysReadableWhenIdentityIsDown() throws Exception {
        when(authorityClient.resolve(any())).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        when(getEvent.getEvent(eventId)).thenReturn(event(EventStatus.PUBLISHED));
        when(listTicketTypes.listTicketTypesForEvent(eventId)).thenReturn(List.of());
        mvc.perform(get("/api/event/{id}", eventId)).andExpect(status().isOk());
        mvc.perform(get("/api/event/{id}/ticket-types", eventId)).andExpect(status().isOk());
        mvc.perform(get("/api/event")).andExpect(status().isOk()); // public catalog needs no Identity
        // a signed-in buyer browsing a public event does not trigger an Identity lookup either
        mvc.perform(get("/api/event/{id}", eventId).with(token("USER"))).andExpect(status().isOk());
    }

    @Test
    void draftAndCancelledEventsAreNeverShownToAnonymousCallers() throws Exception {
        for (EventStatus hidden : List.of(EventStatus.DRAFT, EventStatus.CANCELLED)) {
            when(getEvent.getEvent(eventId)).thenReturn(event(hidden));
            mvc.perform(get("/api/event/{id}", eventId)).andExpect(status().isNotFound());
            mvc.perform(get("/api/event/{id}/ticket-types", eventId)).andExpect(status().isNotFound());
        }
    }

    @Test
    void protectedDraftReadsFailClosedWith503WhenIdentityIsDownAndNeverLeak() throws Exception {
        when(authorityClient.resolve(any())).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        for (EventStatus hidden : List.of(EventStatus.DRAFT, EventStatus.CANCELLED)) {
            when(getEvent.getEvent(eventId)).thenReturn(event(hidden));
            mvc.perform(get("/api/event/{id}", eventId).with(token("ORGANIZER"))).andExpect(status().isServiceUnavailable());
            mvc.perform(get("/api/event/{id}/ticket-types", eventId).with(token("ORGANIZER"))).andExpect(status().isServiceUnavailable());
        }
    }

    @Test
    void aRevokedOwnerCanNoLongerReadTheirDraft() throws Exception {
        when(getEvent.getEvent(eventId)).thenReturn(event(EventStatus.DRAFT));
        when(authorityClient.resolve(any())).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), true)); // organizer role revoked
        when(eventAccess.canManage(any(), any())).thenReturn(false);
        mvc.perform(get("/api/event/{id}", eventId).with(token("ORGANIZER"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/event/{id}/ticket-types", eventId).with(token("ORGANIZER"))).andExpect(status().isNotFound());
    }

    @Test
    void anActiveOwnerReadsTheirDraftAndTheCancelledDetail() throws Exception {
        when(authorityClient.resolve(any())).thenReturn(new CurrentAuthority("ACTIVE", List.of("ORGANIZER"), true));
        when(eventAccess.canManage(any(), any())).thenReturn(true);
        for (EventStatus hidden : List.of(EventStatus.DRAFT, EventStatus.CANCELLED)) {
            when(getEvent.getEvent(eventId)).thenReturn(event(hidden));
            mvc.perform(get("/api/event/{id}", eventId).with(token("ORGANIZER"))).andExpect(status().isOk());
        }
    }
}
