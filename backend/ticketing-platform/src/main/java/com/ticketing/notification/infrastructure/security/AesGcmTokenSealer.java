package com.ticketing.notification.infrastructure.security;

import com.ticketing.notification.application.port.TokenSealerPort;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/** AES-256-GCM, format {@code v1.<keyId>.<iv>.<ciphertext+tag>}. Key from NOTIFICATION_TOKEN_KEY (shared with identity-service); never logged. */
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
            cipher.updateAAD(aad(purpose, eventId, email));
            Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
            return "v1." + keyId + "." + b64.encodeToString(iv) + "." + b64.encodeToString(cipher.doFinal(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot seal e-mail token", e);
        }
    }

    @Override
    public String open(String purpose, String eventId, String email, String sealed) {
        try {
            String[] p = sealed.split("\\.");
            if (p.length != 4 || !"v1".equals(p[0]) || !keyId.equals(p[1])) {
                throw new IllegalArgumentException("Unsupported sealed token");
            }
            Base64.Decoder b64 = Base64.getUrlDecoder();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, b64.decode(p[2])));
            cipher.updateAAD(aad(purpose, eventId, email));
            return new String(cipher.doFinal(b64.decode(p[3])), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalArgumentException("Sealed token cannot be opened for this message");
        }
    }

    private static byte[] aad(String purpose, String eventId, String email) {
        return (purpose + "|" + eventId + "|" + email).getBytes(StandardCharsets.UTF_8);
    }
}
