package com.ticketing.identity.application.service;

import com.ticketing.identity.application.port.UserRepositoryPort;
import com.ticketing.identity.application.port.RefreshTokenRepositoryPort;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;

/**
 * Persists a failed-login attempt in its OWN transaction ({@code REQUIRES_NEW}), committed before
 * control returns to the caller. This is deliberately split out of
 * {@link UserApplicationService#login}: that method is itself {@code @Transactional}, and it
 * throws {@code InvalidCredentialsException} right after recording the failure - left inline, the
 * default rollback-on-RuntimeException behavior would roll back the whole method's transaction,
 * silently discarding the very attempt-count increment the exception was meant to leave behind.
 * {@code REQUIRES_NEW} only takes effect through Spring's proxy, which is why this has to be a
 * separate bean rather than a private/self-invoked method on {@code UserApplicationService}.
 */
@Service
@Slf4j
public class AccountLockoutRecorder {

    private final UserRepositoryPort userRepositoryPort;
    private final RefreshTokenRepositoryPort refreshTokenRepositoryPort;

    private final JdbcTemplate jdbcTemplate;

    public AccountLockoutRecorder(UserRepositoryPort userRepositoryPort) {
        this(userRepositoryPort, null, null);
    }

    public AccountLockoutRecorder(UserRepositoryPort userRepositoryPort,
                                  RefreshTokenRepositoryPort refreshTokenRepositoryPort) {
        this(userRepositoryPort, refreshTokenRepositoryPort, null);
    }

    public AccountLockoutRecorder(UserRepositoryPort userRepositoryPort, JdbcTemplate jdbcTemplate) {
        this(userRepositoryPort, null, jdbcTemplate);
    }

    @Autowired
    public AccountLockoutRecorder(UserRepositoryPort userRepositoryPort,
                                  RefreshTokenRepositoryPort refreshTokenRepositoryPort,
                                  JdbcTemplate jdbcTemplate) {
        this.userRepositoryPort = userRepositoryPort;
        this.refreshTokenRepositoryPort = refreshTokenRepositoryPort;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * With Open-Session-In-View the REQUIRES_NEW transaction below reuses the request's EntityManager when the caller
     * is not itself transactional (login deliberately is not). It would then read the user as it was loaded at the
     * start of the request and lose concurrent failure counts, so the persistence context is cleared once the
     * advisory lock is held. Null in plain unit tests.
     */
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    @Value("${security.account.max-failed-login-attempts}")
    private int maxFailedLoginAttempts;

    /** Null only in plain unit tests. This recorder's REQUIRES_NEW transaction IS the business transaction of the lockout, so events join it. */
    @Autowired(required = false)
    private com.ticketing.identity.audit.IdentityAuditRecorder auditRecorder;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailedAttempt(UUID userId) {
        recordFailedAttemptResult(userId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public FailureOutcome recordFailedAttemptResult(UUID userId) {
        if (jdbcTemplate != null) {
            jdbcTemplate.execute("SELECT pg_advisory_xact_lock(610265020)");
        }
        if (entityManager != null) {
            entityManager.clear();   // read the committed state that earlier (now finished) failures left behind
        }
        FailureOutcome[] outcome = {FailureOutcome.RECORDED};
        userRepositoryPort.findById(userId).ifPresent(user -> {
            if (user.getStatus() == UserStatus.LOCKED) {
                // Lost the race to an earlier failure that already locked the account: report it, but do not
                // count, revoke or log the lockout a second time.
                outcome[0] = FailureOutcome.LOCKED;
                return;
            }
            int before = user.getFailedLoginAttempts();
            int attempts = before + 1;
            user.setFailedLoginAttempts(attempts);
            recordLoginFailure(user, attempts);
            if (attempts >= maxFailedLoginAttempts) {
                boolean finalAdmin = user.getRoles().contains("ADMIN")
                        && isOnlyActiveAdmin(user.getId());
                if (finalAdmin) {
                    Instant until = Instant.now().plusSeconds(15 * 60);
                    user.setPasswordThrottleUntil(until);
                    outcome[0] = FailureOutcome.FINAL_ADMIN_THROTTLED;
                    Long legacyId = appendSecurityEvent("FINAL_ADMIN_PASSWORD_THROTTLE", user);
                    recordPolicyEvent("ADMIN_PASSWORD_THROTTLED", user, legacyId,
                            f -> f.before("failed_attempts", before).after("throttle_seconds", 15 * 60));
                    log.warn("Final ACTIVE ADMIN {} received fixed 15-minute password throttle", user.getEmail());
                } else {
                    user.setStatus(UserStatus.LOCKED);
                    outcome[0] = FailureOutcome.LOCKED;
                    if (refreshTokenRepositoryPort != null) {
                        refreshTokenRepositoryPort.revokeAllForUser(user.getId());
                    }
                    Long legacyId = appendSecurityEvent("ACCOUNT_LOCKOUT", user);
                    recordPolicyEvent("ACCOUNT_LOCKED", user, legacyId,
                            f -> f.before("status", UserStatus.ACTIVE.name(), "failed_attempts", before)
                                    .after("status", UserStatus.LOCKED.name(), "sessions_revoked", refreshTokenRepositoryPort != null));
                    log.warn("User {} locked after {} consecutive failed login attempts", user.getEmail(), attempts);
                }
            }
            user.setUpdatedAt(Instant.now());
            userRepositoryPort.save(user);
        });
        return outcome[0];
    }

    public boolean hasActiveThrottle(User user, Instant now) {
        return user.getPasswordThrottleUntil() != null
                && user.getPasswordThrottleUntil().isAfter(now);
    }

    public long retryAfterSeconds(User user, Instant now) {
        if (user.getPasswordThrottleUntil() == null) {
            return 0;
        }
        long seconds = java.time.Duration.between(now, user.getPasswordThrottleUntil()).getSeconds();
        return Math.max(1, seconds);
    }

    private boolean isOnlyActiveAdmin(UUID userId) {
        if (jdbcTemplate == null) {
            return false;
        }
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users u JOIN user_roles r ON r.user_id = u.id " +
                "WHERE u.status = 'ACTIVE' AND r.role = 'ADMIN'",
                Integer.class);
        return count != null && count == 1
                && Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                        "SELECT EXISTS(SELECT 1 FROM users u JOIN user_roles r ON r.user_id = u.id " +
                        "WHERE u.id = ? AND u.status = 'ACTIVE' AND r.role = 'ADMIN')",
                        Boolean.class, userId));
    }

    /** BATCH-12B: same compatibility switch as admin_user_audit (audit.legacy.security-event.enabled, default on until the cutover is verified). */
    @org.springframework.beans.factory.annotation.Value("${audit.legacy.security-event.enabled:true}")
    private boolean legacyWriterEnabled = true;

    /** Legacy security_event row (kept); returns its id so the new event can reference it, null without a database. */
    private Long appendSecurityEvent(String eventType, User user) {
        if (jdbcTemplate == null || !legacyWriterEnabled) {
            return null;
        }
        return jdbcTemplate.queryForObject(
                "INSERT INTO security_event " +
                "(event_type, subject_email, actor_user_id, detail, created_at) " +
                "VALUES (?, ?, ?, ?, ?) RETURNING id", Long.class,
                eventType, user.getEmail(), user.getId(),
                "Automatic failed-password policy", Timestamp.from(Instant.now()));
    }

    private void recordLoginFailure(User user, int attempts) {
        if (auditRecorder == null) {
            return;
        }
        auditRecorder.recordInTransaction(com.ticketing.identity.audit.AuditFact.of("LOGIN", "DENIED",
                com.ticketing.identity.audit.AuditActor.unauthenticated(), "USER", user.getId().toString())
                .reason("INVALID_CREDENTIALS").metadata("auth_method", "PASSWORD", "failed_attempts", attempts).build());
    }

    private void recordPolicyEvent(String action, User user, Long legacyId,
                                   java.util.function.Consumer<com.ticketing.identity.audit.AuditFact.Builder> payload) {
        if (auditRecorder == null) {
            return;
        }
        var builder = com.ticketing.identity.audit.AuditFact.of(action, "SUCCESS", com.ticketing.identity.audit.AuditActor.system(), "USER", user.getId().toString());
        payload.accept(builder);
        builder.metadata("trigger", "FAILED_PASSWORD_POLICY", "legacy_source", legacyId == null ? null : "security_event", "legacy_id", legacyId);
        auditRecorder.recordInTransaction(builder.build());
    }

    public enum FailureOutcome {
        RECORDED,
        LOCKED,
        FINAL_ADMIN_THROTTLED
    }
}
