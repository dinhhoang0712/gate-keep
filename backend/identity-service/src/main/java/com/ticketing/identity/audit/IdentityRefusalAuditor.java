package com.ticketing.identity.audit;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Audits refusals that happen in the servlet filter chain, before any application service runs: per-IP rate limits and HTTP 403 from the
 * authorization rules. Runs with no transaction active, never throws, and never changes the HTTP decision it observes (an audit failure only
 * increments {@code audit_source_write_failures_total}). Payloads carry no IP address, no path text and no caller-supplied string.
 */
@Component
public class IdentityRefusalAuditor {
    private static final Logger log = LoggerFactory.getLogger(IdentityRefusalAuditor.class);
    private static final Pattern ADMIN_ACTION = Pattern.compile("^/api/user/admin/users/([0-9a-fA-F-]{36})/(status|roles)$");

    private final IdentityAuditRecorder recorder;
    private final AnonymousDenialBudget budget;
    private final AuditActorResolver actors;
    private final MeterRegistry meters;
    private final int windowSeconds;

    public IdentityRefusalAuditor(IdentityAuditRecorder recorder, AnonymousDenialBudget budget, AuditActorResolver actors, MeterRegistry meters,
                                  @org.springframework.beans.factory.annotation.Value("${security.rate-limit.auth-endpoints.window-seconds:60}") int windowSeconds) {
        this.recorder = recorder;
        this.budget = budget;
        this.actors = actors;
        this.meters = meters;
        this.windowSeconds = windowSeconds;
    }

    /** A per-IP rate limit refused {@code route}. Registration is MANDATORY (recorded individually); the others are SUPPLEMENTARY (anonymous budget). */
    public void rateLimited(String route, boolean authenticatedCaller) {
        try {
            switch (route) {
                case "/api/user/register" -> recorder.recordDurably(AuditFact.of("USER_REGISTERED", "DENIED", AuditActor.unauthenticated(), "USER", null)
                        .reason("RATE_LIMITED").metadata("window_seconds", windowSeconds).build());
                case "/api/user/password/forgot" -> budget.recordDenied(AuditFact.of("PASSWORD_RESET_REQUESTED", "DENIED", AuditActor.unauthenticated(), "USER", null)
                        .reason("RATE_LIMITED").metadata("window_seconds", windowSeconds).build());
                case "/api/user/email/verify/resend" -> budget.recordDenied(AuditFact.of("EMAIL_VERIFICATION_REQUESTED", "DENIED", AuditActor.unauthenticated(), "USER", null)
                        .reason("RATE_LIMITED").metadata("window_seconds", windowSeconds).build());
                default -> {
                }
            }
        } catch (RuntimeException e) {
            failed(route, e);
        }
    }

    /** HTTP 403 raised by the authorization rules for an admin mutation; the actor is whoever the verified token resolves to. */
    public void accessDenied(HttpServletRequest request) {
        try {
            Matcher m = ADMIN_ACTION.matcher(request.getRequestURI());
            if (!m.matches() || !"PATCH".equals(request.getMethod())) {
                return;
            }
            String action = m.group(2).equals("roles") ? "ROLE_CHANGED" : "ACCOUNT_STATUS_CHANGED";
            AuditActor actor = actors.currentActor();
            recorder.recordDurably(AuditFact.of(action, "DENIED", actor, "USER", m.group(1).toLowerCase()).reason("ACCESS_DENIED")
                    .metadata("actor_id_source", actor.idSource()).build());
        } catch (RuntimeException e) {
            failed(request.getRequestURI(), e);
        }
    }

    private void failed(String what, RuntimeException e) {
        meters.counter("audit_source_write_failures_total", "action", "REFUSAL").increment();
        log.error("Could not record a request refusal audit event: {}", e.getClass().getSimpleName());
    }
}
