package com.gatekeep.checkin.web;

import com.gatekeep.checkin.application.port.CheckinTimelineBucket;
import com.gatekeep.checkin.application.port.CheckinAnalytics;
import com.gatekeep.checkin.application.port.GetCheckinAnalyticsUseCase;
import com.gatekeep.checkin.application.port.GetCheckinStatsUseCase;
import com.gatekeep.checkin.application.port.GetCheckinTimelineUseCase;
import com.gatekeep.checkin.web.dto.CheckinStatsResponse;
import com.gatekeep.shared.web.ManagementAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** ADMIN, or the ORGANIZER of that event - see SecurityConfig and ManagementAccess. */
@RestController
@RequiredArgsConstructor
public class CheckinDashboardController {

    private final GetCheckinStatsUseCase getCheckinStatsUseCase;
    private final GetCheckinTimelineUseCase getCheckinTimelineUseCase;
    private final GetCheckinAnalyticsUseCase getCheckinAnalyticsUseCase;
    private final ManagementAccess access;

    @GetMapping("/api/checkin/events/{eventId}/stats")
    public CheckinStatsResponse getStats(@PathVariable UUID eventId, @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        access.assertCanManage(eventId, jwt, authentication);
        return CheckinStatsResponse.from(getCheckinStatsUseCase.getStats(eventId));
    }

    @GetMapping("/api/checkin/events/{eventId}/timeline")
    public List<CheckinTimelineBucket> getTimeline(@PathVariable UUID eventId,
                                                   @RequestParam(defaultValue = "15") int bucketMinutes,
                                                   @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        access.assertCanManage(eventId, jwt, authentication);
        return getCheckinTimelineUseCase.getTimeline(eventId, bucketMinutes);
    }

    /** BATCH-11 Check-in Operations dashboard: attempts, unique accepted, online/offline, devices, offline sync conflicts and latency. */
    @GetMapping("/api/checkin/events/{eventId}/analytics")
    public CheckinAnalytics getAnalytics(@PathVariable UUID eventId, @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        access.assertCanManage(eventId, jwt, authentication);
        return getCheckinAnalyticsUseCase.getAnalytics(eventId);
    }
}
