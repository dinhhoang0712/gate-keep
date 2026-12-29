package com.ticketing.notification;

import com.ticketing.notification.infrastructure.security.AesGcmTokenSealer;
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

    private static byte[] key = new byte[32];

    static {
        new SecureRandom().nextBytes(key);
    }

    private AesGcmTokenSealer sealer() {
        var s = new AesGcmTokenSealer();
        ReflectionTestUtils.setField(s, "base64Key", Base64.getEncoder().encodeToString(key));
        ReflectionTestUtils.setField(s, "keyId", "k1");
        ReflectionTestUtils.invokeMethod(s, "init");
        return s;
    }

    /** What identity-service produces, built here straight from the documented format with plain javax.crypto (cross-service compatibility). */
    private String producerSeal(String purpose, String eventId, String email, String token) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        c.updateAAD((purpose + "|" + eventId + "|" + email).getBytes(StandardCharsets.UTF_8));
        Base64.Encoder b = Base64.getUrlEncoder().withoutPadding();
        return "v1.k1." + b.encodeToString(iv) + "." + b.encodeToString(c.doFinal(token.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void opensWhatTheProducerSealedAndOwnRoundTripWorks() throws Exception {
        var s = sealer();
        assertThat(s.open("EMAIL_VERIFICATION", "e1", "a@b.io", producerSeal("EMAIL_VERIFICATION", "e1", "a@b.io", "tok"))).isEqualTo("tok");
        assertThat(s.open("PASSWORD_RESET", "e2", "a@b.io", s.seal("PASSWORD_RESET", "e2", "a@b.io", "tok2"))).isEqualTo("tok2");
    }

    @Test
    void aSealedTokenCannotBeReplayedIntoAnotherPurposeEventOrRecipient() throws Exception {
        var s = sealer();
        String sealed = producerSeal("PASSWORD_RESET", "e1", "a@b.io", "s3cr3t-value");
        assertThatThrownBy(() -> s.open("EMAIL_VERIFICATION", "e1", "a@b.io", sealed)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.open("PASSWORD_RESET", "e9", "a@b.io", sealed)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.open("PASSWORD_RESET", "e1", "evil@b.io", sealed)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.open("PASSWORD_RESET", "e1", "a@b.io", "v1.k1.AAAA.BBBB")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining("s3cr3t-value");
    }

    @Test
    void missingKeyStopsStartup() {
        var s = new AesGcmTokenSealer();
        ReflectionTestUtils.setField(s, "base64Key", "");
        ReflectionTestUtils.setField(s, "keyId", "k1");
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(s, "init")).hasMessageContaining("NOTIFICATION_TOKEN_KEY");
    }
}
