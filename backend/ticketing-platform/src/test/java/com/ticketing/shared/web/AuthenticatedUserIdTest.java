package com.ticketing.shared.web;

import com.ticketing.shared.security.CurrentAuthority;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Stable account id resolution: verified authority first, signed uid claim second, never derived from the email. */
class AuthenticatedUserIdTest {

    private static Jwt jwt(String uid) {
        Jwt.Builder b = Jwt.withTokenValue("t").header("alg", "RS256").subject("Admin@Example.test").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
        if (uid != null) {
            b.claim("uid", uid);
        }
        return b.build();
    }

    private static TestingAuthenticationToken authWith(UUID id) {
        TestingAuthenticationToken a = new TestingAuthenticationToken("u", "p");
        a.setDetails(new CurrentAuthority("ACTIVE", List.of("ADMIN"), true, id));
        return a;
    }

    @Test
    void preferTheVerifiedAuthorityOverTheClaim() {
        UUID authority = UUID.randomUUID();
        assertThat(AuthenticatedUser.userId(jwt(UUID.randomUUID().toString()), authWith(authority))).contains(authority);
    }

    @Test
    void fallBackToTheSignedClaimWhenTheProjectionHasNoId() {
        UUID claim = UUID.randomUUID();
        assertThat(AuthenticatedUser.userId(jwt(claim.toString()), authWith(null))).contains(claim);
        assertThat(AuthenticatedUser.userId(jwt(claim.toString()), null)).contains(claim);
    }

    @Test
    void legacyTokenMalformedOrBlankUidAndNoAuthorityYieldEmptyNeverAnIdDerivedFromEmail() {
        assertThat(AuthenticatedUser.userId(jwt(null), null)).isEmpty();
        assertThat(AuthenticatedUser.userId(jwt("not-a-uuid"), authWith(null))).isEmpty();
        assertThat(AuthenticatedUser.userId(jwt("  "), authWith(null))).isEmpty();
        assertThat(AuthenticatedUser.userId(null, null)).isEmpty();
    }
}
