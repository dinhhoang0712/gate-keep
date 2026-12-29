package com.ticketing.notification.infrastructure.messaging;

import com.ticketing.notification.application.port.SendUserNotificationUseCase;
import com.ticketing.notification.domain.event.EmailVerificationRequestedEvent;
import com.ticketing.notification.domain.event.PasswordResetRequestedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Listens on user-service's account-lifecycle topics - unaffected by the e-commerce->ticketing
 * pivot, ported unchanged from notification-service. */
@Component
@RequiredArgsConstructor
@Slf4j
public class UserEventListener {

    private final SendUserNotificationUseCase sendUserNotificationUseCase;

    @KafkaListener(topics = "${kafka.topic.email-verification-requested}", groupId = "${kafka.consumer.group.notification:ticketing-platform-notification}")
    public void onEmailVerificationRequested(EmailVerificationRequestedEvent event,
                                             @Header(KafkaHeaders.RECEIVED_TIMESTAMP) long publishedAtMillis) {
        log.info("Got message from email-verification-requested topic: eventId={}", event.getEventId());
        sendUserNotificationUseCase.handleEmailVerificationRequested(event, Instant.ofEpochMilli(publishedAtMillis));
    }

    @KafkaListener(topics = "${kafka.topic.password-reset-requested}", groupId = "${kafka.consumer.group.notification:ticketing-platform-notification}")
    public void onPasswordResetRequested(PasswordResetRequestedEvent event,
                                         @Header(KafkaHeaders.RECEIVED_TIMESTAMP) long publishedAtMillis) {
        log.info("Got message from password-reset-requested topic: eventId={}", event.getEventId());
        sendUserNotificationUseCase.handlePasswordResetRequested(event, Instant.ofEpochMilli(publishedAtMillis));
    }
}
