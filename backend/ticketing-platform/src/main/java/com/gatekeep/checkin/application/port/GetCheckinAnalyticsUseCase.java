package com.gatekeep.checkin.application.port;

import java.util.UUID;

public interface GetCheckinAnalyticsUseCase {
    CheckinAnalytics getAnalytics(UUID eventId);
}
