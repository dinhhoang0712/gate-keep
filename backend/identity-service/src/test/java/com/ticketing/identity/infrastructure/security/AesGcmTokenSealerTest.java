package com.ticketing.identity.infrastructure.security;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AesGcmTokenSealerTest {

    private static String newKey() {
        byte[] k = new byte[32];
        new SecureRandom().nextBytes(k);
        return Base64.getEncoder().encodeToString(k);
    }

    private static AesGcmTokenSealer sealer(String key) {
        var s = new AesGcmTokenSealer();
        ReflectionTestUtils.setField(s, "base64Key", key);
        ReflectionTestUtils.setField(s, "keyId", "k1");
        ReflectionTestUtils.invokeMethod(s, "init");
        return s;
    }

    @Test
    void sealedTokenFollowsTheDocumentedFormatAndNeverContainsThePlaintext() throws Exception {
        String key = newKey();
        String sealed = sealer(key).seal("PASSWORD_RESET", "evt-1", "a@b.io", "raw-token-value");
        assertThat(sealed).startsWith("v1.k1.").doesNotContain("raw-token-value");
        String[] p = sealed.split("\\.");
        Base64.Decoder b64 = Base64.getUrlDecoder();
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Base64.getDecoder().decode(key), "AES"), new GCMParameterSpec(128, b64.decode(p[2])));
        c.updateAAD("PASSWORD_RESET|evt-1|a@b.io".getBytes(StandardCharsets.UTF_8));
        assertThat(new String(c.doFinal(b64.decode(p[3])), StandardCharsets.UTF_8)).isEqualTo("raw-token-value");
    }

    @Test
    void everySealUsesAFreshIv() {
        var s = sealer(newKey());
        assertThat(s.seal("EMAIL_VERIFICATION", "e", "a@b.io", "t")).isNotEqualTo(s.seal("EMAIL_VERIFICATION", "e", "a@b.io", "t"));
    }

    @Test
    void missingOrWrongSizedKeyStopsStartup() {
        assertThatThrownBy(() -> sealer("")).hasMessageContaining("NOTIFICATION_TOKEN_KEY");
        assertThatThrownBy(() -> sealer(Base64.getEncoder().encodeToString(new byte[16]))).hasMessageContaining("32");
        assertThatThrownBy(() -> sealer("GENERATE_WITH_openssl_rand_-base64_32")).hasMessageContaining("NOTIFICATION_TOKEN_KEY");
    }
}
