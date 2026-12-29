package com.ticketing.notification.application.service;

import com.ticketing.notification.application.port.NotificationDeliveryPort;
import com.ticketing.notification.application.port.SendUserNotificationUseCase;
import com.ticketing.notification.domain.NotificationType;
import com.ticketing.notification.domain.event.EmailVerificationRequestedEvent;
import com.ticketing.notification.domain.event.PasswordResetRequestedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Identity's account e-mails. Identity keeps ownership of tokens (hash-only, single use, superseded on resend); this module only
 * records a durable delivery that carries the raw token until the row is terminal or past the token's lifetime, then drops it.
 * The row's expires_at stops a very late retry from mailing a link that identity has already expired.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class UserNotificationApplicationService implements SendUserNotificationUseCase {

    private final NotificationDeliveryPort deliveries;
    private final Clock clock;
    private final com.ticketing.notification.application.port.TokenSealerPort sealer;

    @Value("${notification.token-lifetime.verification:PT24H}")
    private Duration verificationLifetime;

    @Value("${notification.token-lifetime.password-reset:PT1H}")
    private Duration passwordResetLifetime;

    @Override
    public void handleEmailVerificationRequested(EmailVerificationRequestedEvent e, Instant publishedAt) {
        if (e == null || !StringUtils.hasText(e.getEventId()) || !StringUtils.hasText(e.getEmail())) {
            throw new IllegalArgumentException("Cannot process email-verification-requested notification: event id or email is missing");
        }
        String key = "EMAIL_VERIFICATION:" + e.getEventId();
        Instant expires = tokenExpiry(publishedAt, verificationLifetime);
        if (!expires.isAfter(clock.instant())) {
            skipExpired(key, NotificationType.EMAIL_VERIFICATION, e.getEmail());
            return;
        }
        deliveries.enqueue(key, NotificationType.EMAIL_VERIFICATION, e.getEmail(), null, null,
                payload(e.getFullName(), sealed("EMAIL_VERIFICATION", e.getEventId(), e.getEmail(), e.getToken(), e.getTokenCiphertext())),
                expires);
    }

    @Override
    public void handlePasswordResetRequested(PasswordResetRequestedEvent e, Instant publishedAt) {
        if (e == null || !StringUtils.hasText(e.getEventId()) || !StringUtils.hasText(e.getEmail())) {
            throw new IllegalArgumentException("Cannot process password-reset-requested notification: event id or email is missing");
        }
        String key = "PASSWORD_RESET:" + e.getEventId();
        Instant expires = tokenExpiry(publishedAt, passwordResetLifetime);
        if (!expires.isAfter(clock.instant())) {
            skipExpired(key, NotificationType.PASSWORD_RESET, e.getEmail());
            return;
        }
        deliveries.enqueue(key, NotificationType.PASSWORD_RESET, e.getEmail(), null, null,
                payload(e.getFullName(), sealed("PASSWORD_RESET", e.getEventId(), e.getEmail(), e.getToken(), e.getTokenCiphertext())),
                expires);
    }

    /**
     * The token's lifetime runs from when identity published the event, not from when this module happens to read it, so replaying
     * history (an offset reset, a new consumer group, a restored topic) can never open a fresh window for an old token. Without a
     * publish time (direct calls) the lifetime starts now.
     */
    private Instant tokenExpiry(Instant publishedAt, Duration lifetime) {
        Instant now = clock.instant();
        Instant origin = publishedAt == null || publishedAt.isAfter(now) ? now : publishedAt;
        return origin.plus(lifetime);
    }

    /** A replayed record whose token is already expired: keep an audit row, store no token, send nothing. */
    private void skipExpired(String dedupKey, NotificationType type, String email) {
        deliveries.enqueueSkipped(dedupKey, type, email, "TOKEN_EXPIRED_BEFORE_INGESTION",
                "Account token was already past its lifetime when the event was read; nothing was stored or sent");
        log.warn("Replayed account notification skipped as expired: type={} dedupKey={}", type, dedupKey);
    }

    /**
     * The delivery row only ever stores the SEALED token. A current event already carries it (validated now, so an undecryptable record
     * goes to the DLT instead of failing silently at send time); a legacy plaintext event is sealed here before it is stored.
     */
    private String sealed(String purpose, String eventId, String email, String plain, String ciphertext) {
        if (StringUtils.hasText(ciphertext)) {
            sealer.open(purpose, eventId, email, ciphertext);
            return ciphertext;
        }
        if (StringUtils.hasText(plain)) {
            return sealer.seal(purpose, eventId, email, plain);
        }
        throw new IllegalArgumentException("Cannot process " + purpose + " notification: token is missing");
    }

    private static Map<String, String> payload(String fullName, String token) {
        Map<String, String> p = new HashMap<>();
        if (StringUtils.hasText(fullName)) {
            p.put("name", fullName);
        }
        p.put("token", token); // sealed, never plaintext
        return p;
    }
}
