package com.ticketing.reporting.web;

import com.ticketing.reporting.application.EventAnalyticsService;
import com.ticketing.shared.web.ManagementAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class EventAnalyticsController {
    private final EventAnalyticsService service;
    private final ManagementAccess access;

    /** viewId is optional for backward compatibility: without it the view is counted once per call (legacy clients). */
    public record ViewRequest(UUID viewId) { }

    @PostMapping("/api/event/{eventId}/views")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void view(@PathVariable UUID eventId, @RequestBody(required = false) ViewRequest body) {
        service.recordView(eventId, body == null ? null : body.viewId());
    }

    @GetMapping("/api/manage/events/{eventId}/analytics")
    public EventAnalyticsService.Analytics analytics(@PathVariable UUID eventId,
            @RequestParam(defaultValue = "7") int days, @RequestParam(defaultValue = "Asia/Ho_Chi_Minh") String timezone,
            @RequestParam(defaultValue = "false") boolean compare,
            @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        access.assertCanManage(eventId, jwt, authentication);
        return service.analytics(eventId, days, timezone, compare);
    }
}
