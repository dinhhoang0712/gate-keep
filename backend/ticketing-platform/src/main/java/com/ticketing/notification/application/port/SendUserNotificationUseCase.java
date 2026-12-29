package com.ticketing.notification.application.port;

import com.ticketing.notification.domain.event.EmailVerificationRequestedEvent;
import com.ticketing.notification.domain.event.PasswordResetRequestedEvent;

/** Handles user-service's two account-lifecycle requests by emailing the user a link built
 * around the event's raw token. */
public interface SendUserNotificationUseCase {
    void handleEmailVerificationRequested(EmailVerificationRequestedEvent event, java.time.Instant publishedAt);

    void handlePasswordResetRequested(PasswordResetRequestedEvent event, java.time.Instant publishedAt);

    default void handleEmailVerificationRequested(EmailVerificationRequestedEvent event) {
        handleEmailVerificationRequested(event, null);
    }

    default void handlePasswordResetRequested(PasswordResetRequestedEvent event) {
        handlePasswordResetRequested(event, null);
    }
}
