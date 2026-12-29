package com.ticketing.identity.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.identity.application.port.UserRepositoryPort;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;

import java.time.Instant;
import java.util.Set;

import jakarta.servlet.FilterChain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CurrentIdentityAuthorityFilterTest {

    private final UserRepositoryPort repository = mock(UserRepositoryPort.class);
    private final CurrentIdentityAuthorityFilter filter = new CurrentIdentityAuthorityFilter(repository, new ObjectMapper());

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void replacesStaleJwtRoleWithCurrentDatabaseRolesBeforeAdminAuthorization() throws Exception {
        when(repository.findByEmail("admin@example.test")).thenReturn(OptionalUser.current("admin@example.test", Set.of("USER")));
        setAuthentication("admin@example.test", Set.of("ADMIN"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (request, result) -> {
        };

        filter.doFilter(request("GET", "/api/user/admin/users"), response, chain);

        var updated = SecurityContextHolder.getContext().getAuthentication();
        assertThat(updated.getAuthorities()).extracting(org.springframework.security.core.GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER");
        assertThat(updated.getDetails()).isEqualTo(new CurrentIdentityAuthorityFilter.CurrentAuthorityDetails(true, "ACTIVE"));
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void deniesLockedAccountsBeforeProtectedControllerRuns() throws Exception {
        when(repository.findByEmail("locked@example.test")).thenReturn(OptionalUser.current(
                "locked@example.test", Set.of("ADMIN"), UserStatus.LOCKED));
        setAuthentication("locked@example.test", Set.of("ADMIN"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request("GET", "/api/user/admin/users"), response, chain);

        assertThat(response.getStatus()).isEqualTo(403);
        verify(chain, never()).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void doesNotLookUpAuthorityForPublicIdentityRoutes() throws Exception {
        setAuthentication("user@example.test", Set.of("ADMIN"));
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request("POST", "/api/user/logout"),
                new MockHttpServletResponse(), chain);

        verify(repository, never()).findByEmail(org.mockito.ArgumentMatchers.anyString());
        verify(chain).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    private void setAuthentication(String subject, Set<String> claimedRoles) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("synthetic.jwt").header("alg", "RS256").subject(subject)
                .issuedAt(now).expiresAt(now.plusSeconds(60)).claim("roles", claimedRoles).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,
                claimedRoles.stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList()));
    }

    private static MockHttpServletRequest request(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod(method);
        request.setRequestURI(path);
        request.setServletPath(path);
        return request;
    }

    private static final class OptionalUser {
        private static java.util.Optional<User> current(String email, Set<String> roles) {
            return current(email, roles, UserStatus.ACTIVE);
        }

        private static java.util.Optional<User> current(String email, Set<String> roles, UserStatus status) {
            return java.util.Optional.of(User.builder().email(email).roles(roles).status(status)
                    .emailVerified(true).build());
        }
    }
}
