package com.ticketing.reporting.web;

import com.ticketing.reporting.application.OrganizerDashboardService;
import com.ticketing.shared.config.CorsConfig;
import com.ticketing.shared.config.SecurityConfig;
import com.ticketing.shared.web.ManagementAccess;
import com.ticketing.shared.application.port.EventAccessPort;
import com.ticketing.shared.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /api/manage/dashboard: who may call it, how the caller's scope reaches the service, and the parameter contract. */
@WebMvcTest(controllers = OrganizerDashboardController.class)
@Import({com.ticketing.support.AuditWebTestConfig.class, com.ticketing.shared.config.ClockConfig.class, SecurityConfig.class, CorsConfig.class,
        GlobalExceptionHandler.class, ManagementAccess.class, com.ticketing.shared.web.ratelimit.InMemoryRateLimiter.class,
        com.ticketing.shared.security.CurrentAuthorityTestConfiguration.class})
class OrganizerDashboardControllerTest {

    @Autowired MockMvc mvc;
    @MockBean OrganizerDashboardService service;
    @MockBean EventAccessPort eventAccess;

    private static RequestPostProcessor as(String subject, String role) {
        return jwt().jwt(j -> j.subject(subject).claim("roles", List.of(role))).authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    private static OrganizerDashboardService.Dashboard empty(String scope) {
        OrganizerDashboardService.Sales zero = new OrganizerDashboardService.Sales(0, 0, 0, 0, 0);
        return new OrganizerDashboardService.Dashboard(Instant.parse("2026-12-26T00:00:00Z"), scope, "Asia/Ho_Chi_Minh", "VND", 30,
                Instant.parse("2026-11-27T00:00:00Z"), Instant.parse("2026-12-27T00:00:00Z"),
                new OrganizerDashboardService.EventCounts(0, 0, 0, 0, 0, 0), zero, zero, new OrganizerDashboardService.RevenueSplit(0, 0, 0),
                new OrganizerDashboardService.Attendance(0, 0, 0), List.of(), List.of(), List.of(), List.of(), 50);
    }

    @Test
    void anOrganizerIsScopedToTheirOwnEmailAndDefaultsTo30DaysInVietnamTime() throws Exception {
        when(service.dashboard(anyBoolean(), any(), anyInt(), any())).thenReturn(empty("OWN"));
        mvc.perform(get("/api/manage/dashboard").with(as("Org@X.com", "ORGANIZER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("OWN"))
                .andExpect(jsonPath("$.eventRowsLimit").value(50));
        verify(service).dashboard(eq(false), eq("org@x.com"), eq(30), eq("Asia/Ho_Chi_Minh"));
    }

    @Test
    void anAdminIsNotScopedAndParametersArePassedThrough() throws Exception {
        when(service.dashboard(anyBoolean(), any(), anyInt(), any())).thenReturn(empty("ALL"));
        mvc.perform(get("/api/manage/dashboard?days=7&timezone=UTC").with(as("admin@x.com", "ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scope").value("ALL"));
        verify(service).dashboard(eq(true), eq("admin@x.com"), eq(7), eq("UTC"));
    }

    @Test
    void aBuyerAndAnAnonymousCallerNeverReachTheService() throws Exception {
        mvc.perform(get("/api/manage/dashboard").with(as("buyer@x.com", "USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/manage/dashboard")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void anInvalidWindowOrTimezoneIs400() throws Exception {
        when(service.dashboard(anyBoolean(), any(), eq(14), any())).thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "days must be 7, 30 or 90"));
        mvc.perform(get("/api/manage/dashboard?days=14").with(as("org@x.com", "ORGANIZER"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/manage/dashboard?days=abc").with(as("org@x.com", "ORGANIZER"))).andExpect(status().isBadRequest());
    }
}
