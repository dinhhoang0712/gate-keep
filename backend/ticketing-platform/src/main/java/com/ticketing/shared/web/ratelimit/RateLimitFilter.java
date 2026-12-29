package com.ticketing.shared.web.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.shared.web.error.ErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Per-client-IP fixed-window rate limit on the state-changing buyer endpoints (reserve, pay, resend
 * - the last also stops the app being used to mail-bomb a holder) - without it one script can hold a whole ticket type's quota hostage for the
 * reservation window, or hammer the payment gateway. Counters are in-memory per instance: good
 * enough for one app instance; a multi-instance deployment replaces {@link InMemoryRateLimiter} with a
 * shared-store {@link RateLimiter} (e.g. Redis) or enforces limits at the reverse proxy instead.
 * <p>
 * The client IP is {@code getRemoteAddr()} unless {@code ticketing.rate-limit.trust-forwarded-for}
 * is true (set it ONLY behind a reverse proxy that overwrites {@code X-Forwarded-For} - otherwise
 * any client could pick its own "IP" and bypass the limit; left false, every client behind a
 * proxy would instead share one bucket). The compose stack uses the narrower
 * {@code ticketing.rate-limit.trusted-proxy-host} instead: see {@link TrustedProxy}.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private record Rule(HttpMethod method, String pattern, String name, int max) {
    }

    private final AntPathMatcher matcher = new AntPathMatcher();
    private final List<Rule> rules;
    private final boolean trustForwardedFor;
    private TrustedProxy trustedProxy = new TrustedProxy("");
    private final ObjectMapper objectMapper;
    private final RateLimiter rateLimiter;
    /** BATCH-07 (F7-11): per device-credential bucket plus a generous per-IP bucket (many gates may share one NAT). Configuration-driven. */
    private final int checkinDevicePerWindow;
    private final int checkinIpPerWindow;

    @Autowired
    public RateLimitFilter(
            @Value("${ticketing.rate-limit.reservations-per-window:10}") int reservationsPerWindow,
            @Value("${ticketing.rate-limit.payments-per-window:20}") int paymentsPerWindow,
            @Value("${ticketing.rate-limit.resends-per-window:5}") int resendsPerWindow,
            @Value("${ticketing.rate-limit.transfers-per-window:5}") int transfersPerWindow,
            @Value("${ticketing.rate-limit.waitlist-per-window:10}") int waitlistPerWindow,
            @Value("${ticketing.rate-limit.trust-forwarded-for:false}") boolean trustForwardedFor,
            ObjectMapper objectMapper,
            RateLimiter rateLimiter,
            @Value("${ticketing.rate-limit.checkin-device-per-window:300}") int checkinDevicePerWindow,
            @Value("${ticketing.rate-limit.checkin-ip-per-window:1500}") int checkinIpPerWindow) {
        this.rules = List.of(
                new Rule(HttpMethod.POST, "/api/ticket-types/*/reservations", "reserve", reservationsPerWindow),
                new Rule(HttpMethod.POST, "/api/payment/requests", "pay", paymentsPerWindow),
                new Rule(HttpMethod.POST, "/api/ticket/*/resend", "resend", resendsPerWindow),
                new Rule(HttpMethod.POST, "/api/ticket/*/transfer", "transfer", transfersPerWindow),
                new Rule(HttpMethod.POST, "/api/ticket-types/*/waitlist", "waitlist", waitlistPerWindow));
        this.checkinDevicePerWindow = checkinDevicePerWindow;
        this.checkinIpPerWindow = checkinIpPerWindow;
        this.trustForwardedFor = trustForwardedFor;
        this.objectMapper = objectMapper;
        this.rateLimiter = rateLimiter;
    }

    @Value("${ticketing.rate-limit.trusted-proxy-host:}")
    void setTrustedProxyHost(String host) {
        this.trustedProxy = new TrustedProxy(host);
    }

    /** For tests: in-memory limiter on the given clock, default limits for the newer rules. */
    RateLimitFilter(int reservationsPerWindow, int paymentsPerWindow, int resendsPerWindow, long windowSeconds,
                    boolean trustForwardedFor, ObjectMapper objectMapper, Clock clock) {
        this(reservationsPerWindow, paymentsPerWindow, resendsPerWindow, 5, 10, trustForwardedFor, objectMapper,
                new InMemoryRateLimiter(windowSeconds * 1000L, clock), 300, 1500);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        RateLimiter.Decision checkinDecision = checkinDecision(request);
        if (checkinDecision != null && !checkinDecision.allowed()) {
            reject(response, checkinDecision);
            return;
        }
        Rule rule = matchingRule(request);
        if (rule == null) {
            chain.doFilter(request, response);
            return;
        }
        RateLimiter.Decision decision = rateLimiter.tryAcquire(rule.name() + '|' + clientIp(request), rule.max());
        if (decision.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        reject(response, decision);
    }

    private void reject(HttpServletResponse response, RateLimiter.Decision decision) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(),
                ErrorResponse.of(HttpStatus.TOO_MANY_REQUESTS, "Too many requests - please try again later", "RATE_LIMITED"));
    }

    /** Check-in (scan, batch and the device session/records reads): the credential bucket and the IP bucket are both consumed; replay is counted like any request. */
    private RateLimiter.Decision checkinDecision(HttpServletRequest request) {
        String uri = request.getRequestURI();
        boolean scan = HttpMethod.POST.matches(request.getMethod()) && (uri.equals("/api/checkin") || uri.equals("/api/checkin/batch"));
        // The scanner's credential-authenticated reads share the budget so the key cannot be probed through them either.
        boolean deviceRead = HttpMethod.GET.matches(request.getMethod()) && (uri.equals("/api/checkin/device/session") || uri.equals("/api/checkin/device/records"));
        if (!scan && !deviceRead) {
            return null;
        }
        RateLimiter.Decision ip = rateLimiter.tryAcquire("checkin-ip|" + clientIp(request), checkinIpPerWindow);
        if (!ip.allowed()) {
            return ip;
        }
        String key = request.getHeader("X-Device-Key");
        if (key == null || key.isBlank()) {
            return ip;
        }
        // Hash only: the raw credential never becomes a map key or appears in logs.
        return rateLimiter.tryAcquire("checkin-device|" + sha256(key), checkinDevicePerWindow);
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private Rule matchingRule(HttpServletRequest request) {
        for (Rule rule : rules) {
            if (rule.method().matches(request.getMethod()) && matcher.match(rule.pattern(), request.getRequestURI())) {
                return rule;
            }
        }
        return null;
    }

    private String clientIp(HttpServletRequest request) {
        if (trustForwardedFor) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                // Left-most entry is the original client when the proxy appends to the chain.
                return forwarded.split(",")[0].trim();
            }
        }
        return trustedProxy.clientIp(request.getRemoteAddr(), request.getHeader("X-Forwarded-For"));
    }
}
