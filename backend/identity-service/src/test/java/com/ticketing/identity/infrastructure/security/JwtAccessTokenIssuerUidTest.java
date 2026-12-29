package com.ticketing.identity.infrastructure.security;

import com.ticketing.identity.application.port.IssuedAccessToken;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Token compatibility: uid is additive, every pre-existing claim keeps its meaning. */
class JwtAccessTokenIssuerUidTest {

    @Test
    void issuedTokenCarriesUidAndKeepsEveryExistingClaimUnchanged() throws Exception {
        Path dir = Files.createTempDirectory("rsa-uid-test");
        RsaKeyProvider keys = new RsaKeyProvider();
        ReflectionTestUtils.setField(keys, "privateKeyPath", dir.resolve("key.pem").toString());
        ReflectionTestUtils.invokeMethod(keys, "init");
        JwtAccessTokenIssuer issuer = new JwtAccessTokenIssuer(keys, "https://issuer.example.test", 900);
        UUID id = UUID.randomUUID();
        User user = User.builder().id(id).email("Admin@Example.test").roles(Set.of("ADMIN", "USER")).status(UserStatus.ACTIVE).emailVerified(true).build();

        IssuedAccessToken issued = issuer.issue(user);
        Jwt jwt = NimbusJwtDecoder.withPublicKey(keys.getPublicKey()).build().decode(issued.token());

        assertThat(jwt.getClaimAsString("uid")).isEqualTo(id.toString());
        assertThat(jwt.getSubject()).as("sub semantics unchanged: the email").isEqualTo("Admin@Example.test");
        assertThat(jwt.getIssuer().toString()).isEqualTo("https://issuer.example.test");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactlyInAnyOrder("ADMIN", "USER");
        assertThat(jwt.getClaimAsBoolean("email_verified")).isTrue();
        assertThat(jwt.getExpiresAt()).isAfter(jwt.getIssuedAt());
    }
}
