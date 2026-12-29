package com.ticketing.identity.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.identity.application.port.UserRepositoryPort;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;
import com.ticketing.identity.web.error.ErrorResponse;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Replaces JWT role snapshots with the current Identity state on the self-profile
 * and administrative routes. Logout and resend remain available for recovery.
 */
public class CurrentIdentityAuthorityFilter extends OncePerRequestFilter {

    private final UserRepositoryPort userRepository;
    private final ObjectMapper objectMapper;
    private final RequestMatcher protectedIdentityRoutes = new OrRequestMatcher(
            new AntPathRequestMatcher("/api/user/me"),
            new AntPathRequestMatcher("/api/user/admin/**"));

    public CurrentIdentityAuthorityFilter(UserRepositoryPort userRepository, ObjectMapper objectMapper) {
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !protectedIdentityRoutes.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var current = SecurityContextHolder.getContext().getAuthentication();
        if (!(current instanceof JwtAuthenticationToken jwtAuthentication)) {
            chain.doFilter(request, response);
            return;
        }

        Jwt jwt = jwtAuthentication.getToken();
        if (jwt.getSubject() == null || jwt.getSubject().isBlank()) {
            writeError(response, HttpStatus.FORBIDDEN, "Account is unavailable");
            return;
        }
        User user;
        try {
            user = userRepository.findByEmail(jwt.getSubject().trim()).orElse(null);
        } catch (DataAccessException ex) {
            writeError(response, HttpStatus.SERVICE_UNAVAILABLE, "Current account authority is unavailable");
            return;
        }
        if (user == null || user.getStatus() != UserStatus.ACTIVE) {
            writeError(response, HttpStatus.FORBIDDEN, "Account is unavailable");
            return;
        }

        // A token that carries uid must agree with the account its subject resolves to; a mismatch is never papered over.
        String tokenUid = jwt.getClaimAsString("uid");
        if (tokenUid != null && user.getId() != null && !tokenUid.equalsIgnoreCase(user.getId().toString())) {
            writeError(response, HttpStatus.FORBIDDEN, "Account is unavailable");
            return;
        }

        List<SimpleGrantedAuthority> authorities = user.getRoles().stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .toList();
        var currentAuthentication = new JwtAuthenticationToken(jwt, authorities, jwtAuthentication.getName());
        currentAuthentication.setDetails(new CurrentAuthorityDetails(user.isEmailVerified(), user.getStatus().name(), user.getId()));
        SecurityContextHolder.getContext().setAuthentication(currentAuthentication);
        chain.doFilter(request, response);
    }

    private void writeError(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), ErrorResponse.of(message));
    }

    /** {@code userId} is the stable account id resolved from the database (never from the email string). */
    public record CurrentAuthorityDetails(boolean emailVerified, String status, java.util.UUID userId) {
        public CurrentAuthorityDetails(boolean emailVerified, String status) {
            this(emailVerified, status, null);
        }
    }
}
