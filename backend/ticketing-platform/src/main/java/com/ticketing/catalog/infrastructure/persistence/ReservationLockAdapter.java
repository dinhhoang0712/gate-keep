package com.ticketing.catalog.infrastructure.persistence;

import com.ticketing.catalog.application.port.ReservationLockPort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Value;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * PostgreSQL transaction-scoped advisory locks (no Redis, no counter table).
 * <p>
 * Account key: first 4 bytes of SHA-256("reservation-account:" + normalized email, UTF-8), read as a big-endian
 * signed int32; namespace {@code 0x0B04_0001} (distinct from the Event Admission Gate's {@code 0x0B03_0001} and from
 * check-in's single-bigint lock). Two accounts may collide on the 32-bit key: they then merely wait for each other -
 * a collision can never let anyone bypass the cap, because the cap is always re-counted after the lock is held.
 */
@org.springframework.stereotype.Repository // so persistence exceptions (lock timeout) are translated to Spring's
public class ReservationLockAdapter implements ReservationLockPort {

    public static final int ACCOUNT_NAMESPACE = 0x0B04_0001;

    @PersistenceContext
    private EntityManager entityManager;

    @Value("${ticketing.reservation.lock-timeout-ms:5000}")
    private long lockTimeoutMs;

    @Override
    public void lockAccount(String normalizedOwnerEmail) {
        entityManager.createNativeQuery("SELECT 1 FROM (SELECT pg_advisory_xact_lock(?1, ?2)) AS account_lock")
                .setParameter(1, ACCOUNT_NAMESPACE)
                .setParameter(2, accountKey(normalizedOwnerEmail))
                .getSingleResult();
    }

    @Override
    public void applyLockTimeout() {
        if (lockTimeoutMs <= 0) {
            return;
        }
        entityManager.createNativeQuery("SELECT set_config('lock_timeout', ?1, true)")
                .setParameter(1, lockTimeoutMs + "ms")
                .getSingleResult();
    }

    public static int accountKey(String normalizedOwnerEmail) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(("reservation-account:" + normalizedOwnerEmail).getBytes(StandardCharsets.UTF_8));
            return ((digest[0] & 0xFF) << 24) | ((digest[1] & 0xFF) << 16) | ((digest[2] & 0xFF) << 8) | (digest[3] & 0xFF);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
