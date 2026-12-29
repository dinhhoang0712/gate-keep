package com.ticketing.identity.web;

import com.ticketing.identity.application.port.UserRepositoryPort;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;
import com.ticketing.identity.web.dto.CurrentAuthorityResponse;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CurrentAuthorityControllerTest {

    private static final String SERVICE_SECRET = "test-only-current-authority-secret-value";

    private final UserRepositoryPort repository = mock(UserRepositoryPort.class);
    private final CurrentAuthorityController controller = new CurrentAuthorityController(repository);

    @BeforeEach
    void configureServiceCredential() {
        ReflectionTestUtils.setField(controller, "configuredServiceCredential", SERVICE_SECRET);
    }

    @Test
    void returnsOnlySortedCurrentAuthorityForTheVerifiedJwtSubject() {
        User user = User.builder().email("admin@example.test").roles(Set.of("USER", "ADMIN"))
                .status(UserStatus.ACTIVE).emailVerified(true).passwordHash("must-not-leak")
                .createdAt(Instant.now()).build();
        when(repository.findByEmail("admin@example.test")).thenReturn(Optional.of(user));

        CurrentAuthorityResponse response = controller.check(jwt("admin@example.test"), SERVICE_SECRET);

        assertThat(response).isEqualTo(new CurrentAuthorityResponse(UserStatus.ACTIVE, java.util.List.of("ADMIN", "USER"), true, null));
        verify(repository).findByEmail("admin@example.test");
    }

    @Test
    void rejectsMissingOrIncorrectServiceCredential() {
        assertThatThrownBy(() -> controller.check(jwt("admin@example.test"), null))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(401);
        assertThatThrownBy(() -> controller.check(jwt("admin@example.test"), "incorrect"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void theAuditServiceHasItsOwnCredentialAndAWeakOrUnsetOneNeverAuthenticates() {
        String auditSecret = "audit-only-current-authority-secret-value-0123";
        User user = User.builder().email("admin@example.test").roles(Set.of("ADMIN")).status(UserStatus.ACTIVE).build();
        when(repository.findByEmail("admin@example.test")).thenReturn(Optional.of(user));
        ReflectionTestUtils.setField(controller, "configuredAuditCredential", auditSecret);
        assertThat(controller.check(jwt("admin@example.test"), auditSecret).roles()).containsExactly("ADMIN");
        assertThat(controller.check(jwt("admin@example.test"), SERVICE_SECRET).roles()).containsExactly("ADMIN"); // the Ticketing credential is unchanged
        assertThatThrownBy(() -> controller.check(jwt("admin@example.test"), "x".repeat(40)))
                .isInstanceOf(ResponseStatusException.class).extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(401);
        ReflectionTestUtils.setField(controller, "configuredAuditCredential", "short");
        assertThatThrownBy(() -> controller.check(jwt("admin@example.test"), "short"))
                .isInstanceOf(ResponseStatusException.class).extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(401);
        ReflectionTestUtils.setField(controller, "configuredAuditCredential", "");
        assertThatThrownBy(() -> controller.check(jwt("admin@example.test"), auditSecret))
                .isInstanceOf(ResponseStatusException.class).extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void rejectsMissingAndNonActiveAccountsWithoutReturningAuthority() {
        when(repository.findByEmail("unknown@example.test")).thenReturn(Optional.empty());
        when(repository.findByEmail("locked@example.test"))
                .thenReturn(Optional.of(User.builder().email("locked@example.test").roles(Set.of("ADMIN"))
                        .status(UserStatus.LOCKED).build()));

        assertThatThrownBy(() -> controller.check(jwt("unknown@example.test"), SERVICE_SECRET))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(403);
        assertThatThrownBy(() -> controller.check(jwt("locked@example.test"), SERVICE_SECRET))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value()).isEqualTo(403);
    }

    private static Jwt jwt(String subject) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("synthetic.jwt").header("alg", "RS256").subject(subject)
                .issuedAt(now).expiresAt(now.plusSeconds(60)).build();
    }

    @Test
    void exposesTheStableAccountIdAndAcceptsATokenWhoseUidAgrees() {
        java.util.UUID id = java.util.UUID.randomUUID();
        User user = User.builder().id(id).email("admin@example.test").roles(Set.of("USER")).status(UserStatus.ACTIVE).emailVerified(true).build();
        when(repository.findByEmail("admin@example.test")).thenReturn(Optional.of(user));

        assertThat(controller.check(jwtWithUid("admin@example.test", id.toString()), SERVICE_SECRET).userId()).isEqualTo(id);
        assertThat(controller.check(jwt("admin@example.test"), SERVICE_SECRET).userId())
                .as("a legacy token without uid is resolved by the verified lookup, never rejected").isEqualTo(id);
    }

    @Test
    void aTokenWhoseUidDisagreesWithItsSubjectsAccountIsDenied() {
        User user = User.builder().id(java.util.UUID.randomUUID()).email("admin@example.test").roles(Set.of("USER")).status(UserStatus.ACTIVE).build();
        when(repository.findByEmail("admin@example.test")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> controller.check(jwtWithUid("admin@example.test", java.util.UUID.randomUUID().toString()), SERVICE_SECRET))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("403");
    }

    private static Jwt jwtWithUid(String subject, String uid) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("synthetic.jwt").header("alg", "RS256").subject(subject).claim("uid", uid)
                .issuedAt(now).expiresAt(now.plusSeconds(60)).build();
    }
}
