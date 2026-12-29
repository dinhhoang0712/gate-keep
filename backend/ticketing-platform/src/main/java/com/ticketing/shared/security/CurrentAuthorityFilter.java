package com.ticketing.shared.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.shared.web.error.ErrorResponse;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

/** Resolves fresh Identity authority only on routes that require a user account. */
public class CurrentAuthorityFilter extends OncePerRequestFilter {

    private final CurrentAuthorityClient authorityClient;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final RequestMatcher protectedUserRoutes = new OrRequestMatcher(
            path("/api/admin/payments/**"),
            path("POST", "/api/event"),
            path("PATCH", "/api/event/*"),
            path("POST", "/api/event/*/ticket-types"),
            path("PATCH", "/api/event/*/ticket-types/*/quota"),
            path("GET", "/api/event/*/tickets"),
            path("PATCH", "/api/ticket/*/status"),
            path("/api/manage/**"),
            path("POST", "/api/checkin/devices"),
            path("GET", "/api/checkin/devices"),
            path("PATCH", "/api/checkin/devices/*/revoke"),
            path("GET", "/api/checkin/events/*/stats"),
            path("GET", "/api/checkin/events/*/timeline"),
            path("GET", "/api/checkin/events/*/records"),
            path("GET", "/api/checkin/events/*/analytics"), // BATCH-11: same current-authority rule as stats/timeline
            path("/api/checkin/offline/designations/**"), // BATCH-08: offline authority lifecycle is ADMIN-only; the role is re-read from the identity authority
            path("POST", "/api/ticket-types/*/reservations"),
            path("POST", "/api/payment/requests"),
            path("GET", "/api/payment/requests/by-reservation/*"),
            path("GET", "/api/payment/capabilities"),
            path("POST", "/api/payment/vnpay/sync/*"),
            path("POST", "/api/payment/requests/*/refund"),
            path("GET", "/api/reservations/*"),
            path("POST", "/api/reservations/*/cancel"),
            path("GET", "/api/ticket/*"),
            path("POST", "/api/ticket/*/resend"),
            path("POST", "/api/ticket/*/transfer"),
            path("POST", "/api/ticket-types/*/waitlist"),
            path("DELETE", "/api/waitlist/*"),
            path("/api/my/**"));

    public CurrentAuthorityFilter(CurrentAuthorityClient authorityClient, ObjectMapper objectMapper) {
        this(authorityClient, objectMapper, null);
    }

    public CurrentAuthorityFilter(CurrentAuthorityClient authorityClient, ObjectMapper objectMapper,
                                   MeterRegistry meterRegistry) {
        this.authorityClient = authorityClient;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
    }

    private static RequestMatcher path(String pattern) {
        return new AntPathRequestMatcher(pattern);
    }

    private static RequestMatcher path(String method, String pattern) {
        return new AntPathRequestMatcher(pattern, method);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !protectedUserRoutes.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var current = SecurityContextHolder.getContext().getAuthentication();
        if (!(current instanceof JwtAuthenticationToken jwtAuthentication)) {
            chain.doFilter(request, response);
            return;
        }

        Timer.Sample sample = meterRegistry == null ? null : Timer.start(meterRegistry);
        String outcome = "success";
        try {
            CurrentAuthority authority = authorityClient.resolve(jwtAuthentication.getToken());
            if (authority.roles().isEmpty()) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Current account authority is unavailable");
            }
            List<SimpleGrantedAuthority> roles = authority.roles().stream()
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                    .toList();
            JwtAuthenticationToken currentAuthentication = new JwtAuthenticationToken(
                    jwtAuthentication.getToken(), roles, jwtAuthentication.getName());
            currentAuthentication.setDetails(authority);
            SecurityContextHolder.getContext().setAuthentication(currentAuthentication);
            chain.doFilter(request, response);
        } catch (ResponseStatusException ex) {
            HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
            if (status == HttpStatus.UNAUTHORIZED || status == HttpStatus.FORBIDDEN) {
                outcome = "denied";
                writeError(response, status, "Current account authority denied");
            } else {
                outcome = "unavailable";
                writeError(response, HttpStatus.SERVICE_UNAVAILABLE, "Current account authority is unavailable");
            }
        } finally {
            if (sample != null) {
                sample.stop(Timer.builder("ticketing.current_authority.duration")
                        .description("Time spent resolving current Identity authority")
                        .tag("outcome", outcome)
                        .register(meterRegistry));
            }
        }
    }

    private void writeError(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), ErrorResponse.of(status, message));
    }
}
