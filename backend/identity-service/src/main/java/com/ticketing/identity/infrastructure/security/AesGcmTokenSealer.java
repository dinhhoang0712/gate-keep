package com.ticketing.identity.infrastructure.security;

import com.ticketing.identity.application.port.TokenSealerPort;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM. Format {@code v1.<keyId>.<iv>.<ciphertext+tag>} (base64url, no padding). The key comes from the environment
 * (NOTIFICATION_TOKEN_KEY, base64 of 32 random bytes: {@code openssl rand -base64 32}); the application refuses to start without a
 * valid one - there is deliberately no plaintext fallback. The key and token values are never logged.
 */
@Component
public class AesGcmTokenSealer implements TokenSealerPort {

    private static final SecureRandom RANDOM = new SecureRandom();

    @Value("${notification.token-encryption.key:}")
    private String base64Key;
    @Value("${notification.token-encryption.key-id:k1}")
    private String keyId;

    private SecretKeySpec key;

    @PostConstruct
    void init() {
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException e) {
            raw = new byte[0];
        }
        if (raw.length != 32) {
            throw new IllegalStateException("NOTIFICATION_TOKEN_KEY is missing or invalid: it must be base64 of exactly 32 random bytes "
                    + "(generate one with: openssl rand -base64 32) and be kept outside the repository");
        }
        key = new SecretKeySpec(raw, "AES");
    }

    @Override
    public String seal(String purpose, String eventId, String email, String rawToken) {
        try {
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            cipher.updateAAD((purpose + "|" + eventId + "|" + email).getBytes(StandardCharsets.UTF_8));
            byte[] ct = cipher.doFinal(rawToken.getBytes(StandardCharsets.UTF_8));
            Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
            return "v1." + keyId + "." + b64.encodeToString(iv) + "." + b64.encodeToString(ct);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("Cannot seal e-mail token", e);
        }
    }
}
