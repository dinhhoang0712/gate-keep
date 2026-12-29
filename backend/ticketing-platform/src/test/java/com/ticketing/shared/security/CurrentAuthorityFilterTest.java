package com.ticketing.shared.security;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

import jakarta.servlet.FilterChain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CurrentAuthorityFilterTest {

    private final CurrentAuthorityClient client = mock(CurrentAuthorityClient.class);
    private final CurrentAuthorityFilter filter = new CurrentAuthorityFilter(client, new ObjectMapper().findAndRegisterModules());

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void replacesStaleAdminClaimWithCurrentUserRoleBeforeProtectedControllerRuns() throws Exception {
        Jwt jwt = jwt("buyer@example.test", List.of("ADMIN"));
        when(client.resolve(jwt)).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), true));
        setAuthentication(jwt, List.of("ADMIN"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (request, result) -> {
        };

        filter.doFilter(request("GET", "/api/admin/payments/00000000-0000-0000-0000-000000000001"),
                response, chain);

        var updated = SecurityContextHolder.getContext().getAuthentication();
        assertThat(updated.getAuthorities()).extracting(org.springframework.security.core.GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER");
        assertThat(updated.getDetails()).isEqualTo(new CurrentAuthority("ACTIVE", List.of("USER"), true));
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void convertsIdentityOutageTo503WithoutContinuingTheChain() throws Exception {
        Jwt jwt = jwt("admin@example.test", List.of("ADMIN"));
        when(client.resolve(jwt)).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        setAuthentication(jwt, List.of("ADMIN"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request("GET", "/api/admin/payments/id"),
                response, chain);

        assertThat(response.getStatus()).isEqualTo(503);
        verify(chain, never()).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void leavesPublicCatalogAndDeviceCredentialPathsIndependent() throws Exception {
        Jwt jwt = jwt("admin@example.test", List.of("ADMIN"));
        setAuthentication(jwt, List.of("ADMIN"));
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request("GET", "/api/event"),
                new MockHttpServletResponse(), chain);

        verify(client, never()).resolve(org.mockito.ArgumentMatchers.any());
        verify(chain).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void currentEmailVerificationStateOverridesTheSignedSnapshot() throws Exception {
        Jwt jwt = Jwt.withTokenValue("synthetic.jwt").header("alg", "RS256").subject("buyer@example.test")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60))
                .claim("roles", List.of("USER")).claim("email_verified", true).build();
        when(client.resolve(jwt)).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), false));
        setAuthentication(jwt, List.of("USER"));

        filter.doFilter(request("POST", "/api/ticket-types/type-id/reservations"),
                new MockHttpServletResponse(), (request, response) -> {
                });

        assertThat(com.ticketing.shared.web.AuthenticatedUser.emailVerified(
                jwt, SecurityContextHolder.getContext().getAuthentication())).isFalse();
    }

    private void setAuthentication(Jwt jwt, List<String> roles) {
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,
                roles.stream().map(role -> new SimpleGrantedAuthority("ROLE_" + role)).toList()));
    }

    private static Jwt jwt(String subject, List<String> roles) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("synthetic.jwt").header("alg", "RS256").subject(subject)
                .issuedAt(now).expiresAt(now.plusSeconds(60)).claim("roles", roles).build();
    }

    private static MockHttpServletRequest request(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod(method);
        request.setRequestURI(path);
        request.setServletPath(path);
        return request;
    }
}
