package com.ticketing.notification.application.service;

import com.ticketing.notification.application.port.EmailSenderPort;
import com.ticketing.notification.application.port.NotificationDeliveryPort;
import com.ticketing.notification.application.port.NotificationDeliveryPort.Due;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Sends queued deliveries. Each pass: (1) lease due rows in one short transaction, (2) talk to SMTP with NO transaction and NO row
 * lock open, (3) record the outcome with a fenced UPDATE (it only applies if this worker's attempt number is still the row's).
 * A crashed worker leaves an expired lease; the row is simply claimed again, bounded by MAX_ATTEMPTS. Retry delays are 1/5/15 minutes
 * after the initial attempt (FR-NTF-01). "SENT" means the provider accepted the message, never that it reached an inbox, and an
 * attempt that dies between provider acceptance and the SENT write can produce a second send (at-least-once; the idempotency header
 * only narrows that window to the provider's 24h memory).
 */
@Component
@ConditionalOnProperty(name = "notification.worker.enabled", havingValue = "true", matchIfMissing = true)
@Slf4j
public class NotificationDeliveryWorker {

    static final List<Duration> RETRY_DELAYS = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15));
    static final int MAX_ATTEMPTS = RETRY_DELAYS.size() + 1;

    private final NotificationDeliveryPort deliveries;
    private final NotificationRenderer renderer;
    private final EmailSenderPort sender;
    private final MailSafetyPolicy safety;
    private final Clock clock;
    private final Counter sent, retried, failed, quota, smtpErrors, skipped, unknown;

    @Value("${notification.worker.batch-size:10}")
    private int batchSize;
    @Value("${notification.worker.lease-seconds:120}")
    private int leaseSeconds;
    @Value("${notification.quota.daily-limit:90}")
    private int dailyLimit;
    @Value("${notification.quota.monthly-limit:2900}")
    private int monthlyLimit;

    public NotificationDeliveryWorker(NotificationDeliveryPort deliveries, NotificationRenderer renderer, EmailSenderPort sender,
                                      MailSafetyPolicy safety, Clock clock, MeterRegistry meters) {
        this.deliveries = deliveries;
        this.renderer = renderer;
        this.sender = sender;
        this.safety = safety;
        this.clock = clock;
        this.sent = meters.counter("notification.delivery.sent");
        this.retried = meters.counter("notification.delivery.retry");
        this.failed = meters.counter("notification.delivery.failed");
        this.quota = meters.counter("notification.delivery.quota_errors");
        this.smtpErrors = meters.counter("notification.delivery.smtp_errors");
        this.skipped = meters.counter("notification.delivery.skipped");
        this.unknown = meters.counter("notification.delivery.unknown");
    }

    @Scheduled(fixedDelayString = "${notification.worker.poll-ms:5000}", initialDelayString = "${notification.worker.initial-delay-ms:10000}")
    public void poll() {
        runOnce();
    }

    /** One pass; returns the number of rows attempted. Public so tests can drive it deterministically. */
    public int runOnce() {
        List<Due> due = deliveries.claimDue(batchSize, leaseSeconds, dailyLimit, monthlyLimit);
        if (due.isEmpty() && deliveries.quotaRoom(dailyLimit, monthlyLimit) <= 0) {
            log.warn("E-mail quota guard: daily limit {} or 30-day limit {} reached or fully leased - deliveries stay PENDING, no attempts consumed",
                    dailyLimit, monthlyLimit);
            quota.increment();
        }
        for (Due d : due) {
            try {
                process(d);
            } catch (RuntimeException e) { // never let one row stop the batch; the lease expiry will bring it back
                log.error("Unexpected error processing delivery {} ({}): {}", d.deliveryId(), d.type(), MailFailureClassifier.sanitize(e));
            }
        }
        return due.size();
    }

    private void process(Due d) {
        Instant now = clock.instant();
        if (d.attempts() > MAX_ATTEMPTS) { // crash-looping row: stop, outcome of the earlier attempts is undetermined
            deliveries.markTerminal(d.deliveryId(), d.attempts(), "UNKNOWN", "ATTEMPTS_EXHAUSTED", "lease expired repeatedly");
            unknown.increment();
            return;
        }
        if (d.expiresAt() != null && !d.expiresAt().isAfter(now)) {
            skip(d, "EXPIRED");
            return;
        }
        String refusal = safety.refusal(d.recipient());
        if (refusal != null) {
            skip(d, refusal);
            return;
        }
        NotificationRenderer.Rendered rendered;
        try {
            rendered = renderer.render(d);
        } catch (RuntimeException e) {
            deliveries.markTerminal(d.deliveryId(), d.attempts(), "FAILED", "RENDER_ERROR", MailFailureClassifier.sanitize(e));
            failed.increment();
            return;
        }
        if (rendered.skipReason() != null) {
            skip(d, rendered.skipReason());
            return;
        }
        try {
            sender.send(rendered.email());
        } catch (RuntimeException e) {
            onFailure(d, e);
            return;
        }
        deliveries.markSent(d.deliveryId(), d.attempts());
        sent.increment();
        log.info("Delivery {} ({}) accepted by the mail provider on attempt {}", d.deliveryId(), d.type(), d.attempts());
    }

    private void onFailure(Due d, RuntimeException e) {
        var result = MailFailureClassifier.classify(e);
        String error = MailFailureClassifier.sanitize(e);
        smtpErrors.increment();
        if (result.kind() == MailFailureClassifier.Kind.QUOTA) {
            quota.increment();
        }
        if (result.kind() == MailFailureClassifier.Kind.PERMANENT) {
            deliveries.markTerminal(d.deliveryId(), d.attempts(), "FAILED", result.code(), error);
            failed.increment();
        } else if (d.attempts() >= MAX_ATTEMPTS) {
            boolean ambiguous = result.kind() == MailFailureClassifier.Kind.AMBIGUOUS;
            deliveries.markTerminal(d.deliveryId(), d.attempts(), ambiguous ? "UNKNOWN" : "FAILED", result.code(), error);
            (ambiguous ? unknown : failed).increment();
        } else {
            deliveries.markRetry(d.deliveryId(), d.attempts(), clock.instant().plus(RETRY_DELAYS.get(d.attempts() - 1)), result.code(), error);
            retried.increment();
        }
        log.warn("Delivery {} ({}) attempt {} failed: {} {}", d.deliveryId(), d.type(), d.attempts(), result.kind(), result.code());
    }

    private void skip(Due d, String reason) {
        deliveries.markTerminal(d.deliveryId(), d.attempts(), "SKIPPED", reason, null);
        skipped.increment();
    }
}
