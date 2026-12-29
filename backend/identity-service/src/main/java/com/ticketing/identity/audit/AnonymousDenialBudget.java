package com.ticketing.identity.audit;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * XA-22 control for denials caused by UNAUTHENTICATED callers (unknown account, locked/throttled account, ...): their volume is chosen by the
 * attacker, so each fixed window stores at most {@code max-per-window} full events. Nothing is dropped silently: every refusal beyond the budget is
 * counted ({@code audit_anonymous_denials_suppressed_total}) and, when the window closes, ONE aggregate event
 * (LOGIN / DENIED / ANONYMOUS_DENIAL_OVERFLOW with {@code suppressed_count} and {@code window_seconds}) is recorded durably, so the evidence says
 * exactly how many denials were collapsed. Denials of a known account that arrive as part of a state change (wrong password counter, lockout,
 * throttle) are NOT subject to this budget; they are bounded by the lockout/throttle policy and written atomically with it.
 * The payload of every event is bounded by construction: only enumerated values, no request-supplied strings.
 */
@Component
public class AnonymousDenialBudget {
    private static final Logger log = LoggerFactory.getLogger(AnonymousDenialBudget.class);

    private static final class Window {
        long start;
        int used;
        long suppressed;
    }

    private final IdentityAuditRecorder recorder;
    private final MeterRegistry meters;
    private final int maxPerWindow;
    private final long windowMillis;
    private final Clock clock;
    private final java.util.Map<String, Window> windows = new java.util.HashMap<>();

    @org.springframework.beans.factory.annotation.Autowired
    public AnonymousDenialBudget(IdentityAuditRecorder recorder, MeterRegistry meters,
                                 @Value("${audit.anonymous-denial.max-per-window:200}") int maxPerWindow,
                                 @Value("${audit.anonymous-denial.window-seconds:60}") long windowSeconds) {
        this(recorder, meters, maxPerWindow, windowSeconds, Clock.systemUTC());
    }

    AnonymousDenialBudget(IdentityAuditRecorder recorder, MeterRegistry meters, int maxPerWindow, long windowSeconds, Clock clock) {
        this.recorder = recorder;
        this.meters = meters;
        this.maxPerWindow = maxPerWindow;
        this.windowMillis = windowSeconds * 1000L;
        this.clock = clock;
    }

    /**
     * Records the denial durably unless this action's window budget is exhausted. Never throws for audit problems (the business refusal must not be
     * masked); throws IllegalArgumentException for a MANDATORY or unknown catalog action, because mandatory events must never be aggregated.
     * Must run outside a transaction.
     */
    public void recordDenied(AuditFact fact) {
        var entry = com.ticketing.audit.contract.AuditCatalog.defaultCatalog().entry(fact.action());
        if (entry == null || entry.mandatory()) {
            throw new IllegalArgumentException("Only SUPPLEMENTARY catalog actions may use the anonymous denial budget: " + fact.action());
        }
        long overflow;
        boolean store;
        synchronized (this) {
            Window w = windows.computeIfAbsent(fact.action(), k -> {
                Window n = new Window();
                n.start = clock.millis();
                return n;
            });
            overflow = rollIfElapsed(w);
            store = w.used < maxPerWindow;
            if (store) {
                w.used++;
            } else {
                w.suppressed++;
            }
        }
        writeOverflow(fact.action(), overflow);
        if (!store) {
            meters.counter("audit_anonymous_denials_suppressed_total", "action", fact.action()).increment();
            return;
        }
        try {
            recorder.recordDurably(fact);
        } catch (RuntimeException e) {
            meters.counter("audit_source_write_failures_total", "action", fact.action()).increment();
            log.error("Could not record the {} denial audit event: {}", fact.action(), e.getClass().getSimpleName());
        }
    }

    /** Closes every elapsed window even when no new denial arrives, so a burst followed by silence still gets its aggregate event. */
    @Scheduled(fixedDelayString = "${audit.anonymous-denial.flush-ms:15000}")
    public void flush() {
        java.util.Map<String, Long> pending = new java.util.HashMap<>();
        synchronized (this) {
            windows.forEach((action, w) -> {
                long n = rollIfElapsed(w);
                if (n > 0) {
                    pending.put(action, n);
                }
            });
        }
        pending.forEach(this::writeOverflow);
    }

    private long rollIfElapsed(Window w) {
        long now = clock.millis();
        if (now - w.start < windowMillis) {
            return 0;
        }
        w.start = now;
        w.used = 0;
        long pending = w.suppressed;
        w.suppressed = 0;
        return pending;
    }

    private void writeOverflow(String action, long count) {
        if (count <= 0) {
            return;
        }
        try {
            recorder.recordDurably(AuditFact.of(action, "DENIED", AuditActor.unauthenticated(), "USER", null).reason("ANONYMOUS_DENIAL_OVERFLOW")
                    .metadata("suppressed_count", count, "window_seconds", windowMillis / 1000L).build());
        } catch (RuntimeException e) {
            synchronized (this) {
                windows.get(action).suppressed += count; // keep the count for the next window instead of losing it
            }
            meters.counter("audit_source_write_failures_total", "action", action).increment();
            log.error("Could not record the anonymous denial overflow event for {}: {}", action, e.getClass().getSimpleName());
        }
    }
}
