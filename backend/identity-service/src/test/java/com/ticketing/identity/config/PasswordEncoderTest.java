package com.ticketing.identity.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordEncoderTest {
    private PasswordEncoder encoder() {
        Map<String, PasswordEncoder> encoders = new HashMap<>();
        encoders.put("argon2", new Argon2PasswordEncoder(16, 32, 1, 19456, 2));
        encoders.put("bcrypt", new BCryptPasswordEncoder());
        DelegatingPasswordEncoder encoder = new DelegatingPasswordEncoder("argon2", encoders);
        encoder.setDefaultPasswordEncoderForMatches(new BCryptPasswordEncoder());
        return encoder;
    }

    @Test
    void newPasswordUsesArgon2AndVerifiesExactText() {
        PasswordEncoder encoder = encoder();
        String hash = encoder.encode("correct-password");

        assertThat(hash).startsWith("{argon2}");
        assertThat(encoder.matches("correct-password", hash)).isTrue();
        assertThat(encoder.matches("wrong-password", hash)).isFalse();
    }

    @Test
    void legacyBCryptWithoutPrefixRemainsVerifiable() {
        PasswordEncoder encoder = encoder();
        BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();
        String legacyHash = bcrypt.encode("legacy-password");

        assertThat(encoder.matches("legacy-password", legacyHash)).isTrue();
        assertThat(encoder.matches("wrong-password", legacyHash)).isFalse();
    }
}
