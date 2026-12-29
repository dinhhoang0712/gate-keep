package com.ticketing.audit.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Every {@code /api/admin/audit/**} request is authorized against Identity's CURRENT view of the account, on each request, uncached.
 * The token only proves who is calling: its roles claim is never trusted (a revoked or demoted administrator is refused at once, even with an
 * unexpired token that still says ADMIN). Legacy tokens without a {@code uid} claim work because the stable id comes from the authority answer.
 * A refused caller on a self-audited route is recorded as DENIED before the 403 is returned. If Identity cannot answer, the request fails closed (503).
 */
public class AdminAuthorityFilter extends OncePerRequestFilter {
    public static final String ACTOR_ATTRIBUTE = "audit.actor";
    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    private final AuthorityResolver resolver;
    private final SelfAuditRecorder selfAudit;
    private final ObjectMapper json;
    private final MeterRegistry meters;

    public AdminAuthorityFilter(AuthorityResolver resolver, SelfAuditRecorder selfAudit, ObjectMapper json, MeterRegistry meters) {
        this.resolver = resolver;
        this.selfAudit = selfAudit;
        this.json = json;
        this.meters = meters;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/admin/audit");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        var current = SecurityContextHolder.getContext().getAuthentication();
        if (!(current instanceof JwtAuthenticationToken jwtAuth)) {
            chain.doFilter(request, response); // the security chain answers 401
            return;
        }
        CurrentAuthority authority;
        try {
            authority = resolver.resolve(jwtAuth.getToken().getTokenValue());
        } catch (AuthorityResolver.Denied e) {
            count("denied");
            write(response, HttpStatus.FORBIDDEN, "AUTHORITY_DENIED");
            return;
        } catch (AuthorityResolver.Unavailable e) {
            count("unavailable");
            write(response, HttpStatus.SERVICE_UNAVAILABLE, "AUTHORITY_UNAVAILABLE");
            return;
        }
        if (!authority.isActiveAdmin()) {
            count("not_admin");
            String action = auditedAction(request);
            if (action != null) {
                try {
                    selfAudit.record(action, "DENIED", "NOT_ADMIN", authority, deniedResourceId(action, request));
                } catch (RuntimeException e) {
                    // the refusal stands regardless; a missing DENIED record is visible as a metric
                    count("denied_audit_failed");
                }
            }
            write(response, HttpStatus.FORBIDDEN, "ADMIN_REQUIRED");
            return;
        }
        count("admin");
        var granted = authority.roles().stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList();
        var refreshed = new JwtAuthenticationToken(jwtAuth.getToken(), granted, jwtAuth.getName());
        refreshed.setDetails(authority);
        SecurityContextHolder.getContext().setAuthentication(refreshed);
        request.setAttribute(ACTOR_ATTRIBUTE, authority);
        chain.doFilter(request, response);
    }

    /** The self-audited routes of doc 17; a plain list search is a metric only. */
    static String auditedAction(HttpServletRequest r) {
        String path = r.getRequestURI();
        String method = r.getMethod();
        if ("GET".equals(method) && path.matches("/api/admin/audit/events/[^/]+")) return SelfAuditRecorder.READ;
        if ("GET".equals(method) && path.matches("/api/admin/audit/correlations/[^/]+")) return SelfAuditRecorder.READ;
        if ("POST".equals(method) && path.equals("/api/admin/audit/replay")) return SelfAuditRecorder.REPLAY;
        if ("GET".equals(method) && path.equals("/api/admin/audit/export")) return SelfAuditRecorder.EXPORT;
        return null;
    }

    private static String deniedResourceId(String action, HttpServletRequest r) {
        if (SelfAuditRecorder.READ.equals(action)) {
            String last = r.getRequestURI().substring(r.getRequestURI().lastIndexOf('/') + 1);
            return SAFE_ID.matcher(last).matches() ? last : null; // a malformed target is never copied into the audit record
        }
        return UUID.randomUUID().toString();
    }

    private void count(String result) {
        if (meters != null) {
            meters.counter("audit_query_authority_total", "result", result).increment();
        }
    }

    private void write(HttpServletResponse response, HttpStatus status, String code) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getWriter(), ProblemJson.problem(status, code));
    }
}
