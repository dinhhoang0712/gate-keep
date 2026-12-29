package com.ticketing.checkin.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.ticketing.catalog.infrastructure.security.RsaKeyProvider;
import com.ticketing.checkin.application.port.DeviceRepositoryPort;
import com.ticketing.checkin.application.port.OfflineAuthorityPort;
import com.ticketing.checkin.application.port.OfflineAuthorityPort.Designation;
import com.ticketing.checkin.domain.exception.OfflineSyncException;
import com.ticketing.checkin.domain.model.CheckinDevice;
import com.ticketing.checkin.domain.model.DeviceStatus;
import com.ticketing.checkin.domain.model.OfflineAuthorityState;
import com.ticketing.checkin.infrastructure.security.ApiKeyHasher;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.ticketing.checkin.domain.exception.OfflineSyncException.*;

/**
 * Builds and signs the trust bundle (JWS RS256, ADR-B08-03). The bundle signing key is DEDICATED and optional (D-B08-06 is still open): with no key
 * configured the endpoint fails closed with {@code OFFLINE_BUNDLE_NOT_CONFIGURED} and nothing is issued. The key is never the QR key and is never
 * committed; the device pins {@link #pinnedVerificationKey()} received over the authenticated admin channel, never a key found inside a bundle.
 */
@Service
@RequiredArgsConstructor
public class TrustBundleService {

    private final DeviceRepositoryPort devices;
    private final OfflineAuthorityPort authority;
    private final ApiKeyHasher apiKeyHasher;
    private final RsaKeyProvider qrKeys;
    private final Clock clock;
    private final ObjectMapper mapper;

    @Value("${ticketing.checkin.offline.bundle-signing-key-path:}")
    private String keyPath = "";
    /** Explicit kid of the signing key (required when a key path is configured; there is deliberately no default that could be shared across environments). */
    @Value("${ticketing.checkin.offline.bundle-key-id:}")
    private String keyId = "";
    /** Manual rotation: previously used keys that still verify bundles in circulation, as {@code kid=/path/to/public-key.pem} entries separated by commas. */
    @Value("${ticketing.checkin.offline.bundle-retiring-keys:}")
    private String retiringKeys = "";
    @Value("${ticketing.checkin.offline.bundle-ttl-seconds:21600}")
    private long ttlSeconds = 21600;

    private volatile RSAKey signingKey;

    static final Duration NOT_BEFORE_SKEW = Duration.ofSeconds(60);

    public record Bundle(String jws, int snapshotVersion, Instant notAfter) { }

    /** One verification key a device may pin. The fingerprint (RFC 7638 SHA-256 thumbprint, hex) is what the operator compares out of band. */
    public record PinnedKey(String kid, Map<String, Object> jwk, String fingerprint, boolean current) { }

    /** The current key first, then the retiring ones. Fails closed when no valid signing key is configured. */
    public List<PinnedKey> pinnedVerificationKeys() {
        RSAKey k = key();
        List<PinnedKey> out = new java.util.ArrayList<>();
        out.add(pinned(k.toPublicJWK(), keyId, true));
        for (String entry : retiringKeys.split(",")) {
            if (entry.isBlank()) continue;
            String[] kv = entry.trim().split("=", 2);
            if (kv.length != 2 || kv[0].isBlank() || kv[0].trim().equals(keyId)) {
                throw new OfflineSyncException(BUNDLE_NOT_CONFIGURED, "A retiring bundle key entry is malformed or reuses the current kid");
            }
            try {
                String pem = Files.readString(Path.of(kv[1].trim())).replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
                RSAPublicKey pub = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new java.security.spec.X509EncodedKeySpec(Base64.getDecoder().decode(pem)));
                out.add(pinned(new RSAKey.Builder(pub).keyID(kv[0].trim()).build(), kv[0].trim(), false));
            } catch (java.io.IOException | java.security.GeneralSecurityException | RuntimeException e) {
                throw new OfflineSyncException(BUNDLE_NOT_CONFIGURED, "A retiring bundle key could not be loaded");
            }
        }
        return out;
    }

    private static PinnedKey pinned(RSAKey publicKey, String kid, boolean current) {
        try {
            Map<String, Object> jwk = new LinkedHashMap<>(publicKey.toPublicJWK().toJSONObject());
            jwk.put("kid", kid);
            return new PinnedKey(kid, jwk, java.util.HexFormat.of().formatHex(publicKey.computeThumbprint().decode()), current);
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    public Bundle issue(String deviceKey, UUID designationId, int epoch) {
        RSAKey key = key();
        pinnedVerificationKeys(); // a malformed rotation configuration is a configuration error: issue nothing
        CheckinDevice device = deviceKey == null || deviceKey.isBlank() ? null : devices.findByApiKeyHash(apiKeyHasher.hash(deviceKey)).orElse(null);
        if (device == null) throw new OfflineSyncException(DEVICE_NOT_FOUND, "Unknown device");
        if (device.getStatus() == DeviceStatus.REVOKED) throw new OfflineSyncException(DEVICE_REVOKED, "The device was revoked");
        Designation d = authority.find(designationId).orElseThrow(() -> new OfflineSyncException(AUTHORITY_NOT_ACTIVE, "No such authority for this device"));
        if (!d.deviceId().equals(device.getDeviceId()) || d.epoch() != epoch || d.state() != OfflineAuthorityState.ACTIVE) {
            throw new OfflineSyncException(AUTHORITY_NOT_ACTIVE, "No such authority for this device");
        }
        var snapshot = authority.latestSnapshot(designationId).orElseThrow(() -> new OfflineSyncException(AUTHORITY_NOT_ACTIVE, "No snapshot has been cut for this authority"));
        Instant now = clock.instant();
        Instant notAfter = now.plus(Duration.ofSeconds(ttlSeconds));
        Map<String, Object> qrKey = new LinkedHashMap<>();
        qrKey.put("kid", RsaKeyProvider.KEY_ID);
        qrKey.put("jwk", new RSAKey.Builder((RSAPublicKey) qrKeys.getPublicKey()).build().toJSONObject());
        qrKey.put("status", "ACTIVE");
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("designationId", d.designationId().toString());
        claims.put("eventId", d.eventId().toString());
        claims.put("deviceId", d.deviceId().toString());
        claims.put("authorityEpoch", d.epoch());
        // Back-dated by a fixed skew allowance: a scanner estimates server time with a calibration uncertainty, so a bundle whose
        // notBefore were the exact issue instant would be rejected as "not yet valid" by the very device it was issued to (found live, F8-23).
        claims.put("notBefore", now.minus(NOT_BEFORE_SKEW).toEpochMilli());
        claims.put("notAfter", notAfter.toEpochMilli());
        claims.put("snapshotVersion", snapshot.version());
        claims.put("denyDigest", snapshot.denyDigest());
        claims.put("deniedTicketIds", snapshot.deniedTicketIds().stream().map(UUID::toString).toList());
        claims.put("qrKeys", List.of(qrKey));
        try {
            JWSObject jws = new JWSObject(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(keyId).build(), new Payload(mapper.writeValueAsString(claims)));
            jws.sign(new RSASSASigner(key));
            return new Bundle(jws.serialize(), snapshot.version(), notAfter);
        } catch (JOSEException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Trust bundle could not be signed", e);
        }
    }

    private RSAKey key() {
        RSAKey k = signingKey;
        if (k != null) return k;
        if (keyPath == null || keyPath.isBlank() || keyId == null || keyId.isBlank()) {
            throw new OfflineSyncException(BUNDLE_NOT_CONFIGURED, "No trust bundle signing key is configured");
        }
        synchronized (this) {
            if (signingKey == null) {
                try {
                    String pem = Files.readString(Path.of(keyPath)).replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
                    RSAPrivateCrtKey priv = (RSAPrivateCrtKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
                    RSAPublicKey pub = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(priv.getModulus(), priv.getPublicExponent()));
                    if (pub.getModulus().bitLength() < 2048 || pub.getModulus().equals(qrKeys.getPublicKey().getModulus())) {
                        throw new IllegalArgumentException("The bundle signing key must be RSA >= 2048 and distinct from the ticket QR key");
                    }
                    signingKey = new RSAKey.Builder(pub).privateKey(priv).keyID(keyId).build();
                } catch (java.io.IOException | java.security.GeneralSecurityException | RuntimeException e) {
                    throw new OfflineSyncException(BUNDLE_NOT_CONFIGURED, "The trust bundle signing key could not be loaded");
                }
            }
            return signingKey;
        }
    }
}
