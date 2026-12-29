package com.ticketing.reporting.web;

import com.ticketing.reporting.application.OrganizerDashboardService;
import com.ticketing.shared.domain.Actor;
import com.ticketing.shared.web.ManagementAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Cross-event dashboard of the organizer space. /api/manage/** already requires ADMIN or ORGANIZER (SecurityConfig); the data is scoped to the
 * events the caller may manage (everything for an ADMIN, own events for an ORGANIZER) inside the SQL itself.
 */
@RestController
@RequiredArgsConstructor
public class OrganizerDashboardController {

    private final OrganizerDashboardService service;
    private final ManagementAccess access;

    @GetMapping("/api/manage/dashboard")
    public OrganizerDashboardService.Dashboard dashboard(@RequestParam(defaultValue = "30") int days,
                                                         @RequestParam(defaultValue = "Asia/Ho_Chi_Minh") String timezone,
                                                         @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        Actor actor = access.actor(jwt, authentication);
        if (actor == null || !actor.admin() && !actor.organizer()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Forbidden");
        }
        return service.dashboard(actor.admin(), actor.email(), days, timezone);
    }
}
