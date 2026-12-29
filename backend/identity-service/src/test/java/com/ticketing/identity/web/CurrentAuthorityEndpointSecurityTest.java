package com.ticketing.identity.web;

import com.ticketing.identity.application.port.UserRepositoryPort;
import com.ticketing.identity.config.CorsConfig;
import com.ticketing.identity.config.SecurityConfig;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;
import com.ticketing.identity.infrastructure.security.RsaKeyProvider;
import com.ticketing.identity.web.error.GlobalExceptionHandler;

import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(value = CurrentAuthorityController.class,
        properties = "security.internal.authority.shared-secret=endpoint-test-secret-with-more-than-32-chars")
@Import({SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class})
class CurrentAuthorityEndpointSecurityTest {

    private static final String SERVICE_SECRET = "endpoint-test-secret-with-more-than-32-chars";

    @Autowired MockMvc mvc;
    @MockBean UserRepositoryPort users;
    @MockBean JwtDecoder jwtDecoder;
    @MockBean RsaKeyProvider rsaKeyProvider;

    @Test
    void requiresAValidBearerJwtAndTicketingServiceCredential() throws Exception {
        mvc.perform(post("/internal/v1/authority/check")
                        .header("X-Ticketing-Service-Credential", SERVICE_SECRET))
                .andExpect(status().isUnauthorized());
        verify(users, never()).findByEmail(org.mockito.ArgumentMatchers.anyString());

        mvc.perform(post("/internal/v1/authority/check")
                        .with(jwt().jwt(j -> j.subject("admin@example.test")))
                        .header("X-Ticketing-Service-Credential", "wrong-service-secret"))
                .andExpect(status().isUnauthorized());
        verify(users, never()).findByEmail(org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void returnsCurrentMinimalProjectionForPairedCredentials() throws Exception {
        when(users.findByEmail("admin@example.test")).thenReturn(Optional.of(User.builder()
                .email("admin@example.test").roles(Set.of("USER", "ADMIN")).status(UserStatus.ACTIVE)
                .emailVerified(true).passwordHash("must-not-leak").build()));

        mvc.perform(post("/internal/v1/authority/check")
                        .with(jwt().jwt(j -> j.subject("admin@example.test").claim("roles", Set.of("USER"))))
                        .header("X-Ticketing-Service-Credential", SERVICE_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subject\":\"victim@example.test\",\"roles\":[\"ADMIN\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.roles[0]").value("ADMIN"))
                .andExpect(jsonPath("$.roles[1]").value("USER"))
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        verify(users).findByEmail("admin@example.test");
        verify(users, never()).findByEmail("victim@example.test");
    }
}
