package com.ticketing.identity.application.service;

import com.ticketing.identity.application.port.GetUserByIdUseCase;
import com.ticketing.identity.application.port.ListUsersUseCase;
import com.ticketing.identity.application.port.RefreshTokenRepositoryPort;
import com.ticketing.identity.application.port.UpdateUserRolesUseCase;
import com.ticketing.identity.application.port.UpdateUserStatusUseCase;
import com.ticketing.identity.application.port.UserRepositoryPort;
import com.ticketing.identity.domain.exception.UserNotFoundException;
import com.ticketing.identity.domain.exception.ConflictException;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;

import java.time.Instant;
import java.sql.Timestamp;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Implements every ROLE_ADMIN-gated user-management use case - see web.AdminUserController for
 * the access rule (SecurityConfig requires ROLE_ADMIN on the whole /api/user/admin/** path).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminUserApplicationService implements
        ListUsersUseCase, GetUserByIdUseCase, UpdateUserStatusUseCase, UpdateUserRolesUseCase {

    private final UserRepositoryPort userRepositoryPort;
    private final RefreshTokenRepositoryPort refreshTokenRepositoryPort;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * BATCH-12B: the legacy admin_user_audit row is a compatibility write that duplicates the ROLE_CHANGED / ACCOUNT_STATUS_CHANGED source
     * event. It stays ON until the Development cutover has verified the historical import and the central store; then it is switched off
     * with audit.legacy.admin-user-audit.enabled=false (the live event simply carries no legacy link). No reader of the table exists.
     */
    @org.springframework.beans.factory.annotation.Value("${audit.legacy.admin-user-audit.enabled:true}")
    private boolean legacyWriterEnabled = true;

    /** Null only in plain unit tests; the Spring wiring test asserts both are present in the application context. */
    @Autowired(required = false)
    private com.ticketing.identity.audit.IdentityAuditRecorder auditRecorder;

    @Autowired(required = false)
    private com.ticketing.identity.audit.AuditActorResolver actorResolver;

    @Override
    public Page<User> list(Pageable pageable) {
        return userRepositoryPort.findAll(pageable);
    }

    @Override
    public Page<User> search(String q, String role, UserStatus status, Pageable pageable) {
        return userRepositoryPort.search(q, role, status, pageable);
    }

    @Override
    public User getById(UUID id) {
        return userRepositoryPort.findByIdForRead(id)
                .orElseThrow(() -> new UserNotFoundException("No user with id " + id));
    }

    /** Locked read for the mutation paths (inside the admin advisory lock and a read-write transaction). */
    private User loadForUpdate(UUID id) {
        return userRepositoryPort.findById(id)
                .orElseThrow(() -> new UserNotFoundException("No user with id " + id));
    }

    @Override
    @Transactional
    public User updateStatus(UUID id, UserStatus status) {
        acquireAdminMutationLock();
        User user = loadForUpdate(id);
        Set<String> beforeRoles = new HashSet<>(user.getRoles());
        UserStatus beforeStatus = user.getStatus();
        if (status != UserStatus.ACTIVE && beforeStatus == UserStatus.ACTIVE
                && beforeRoles.contains("ADMIN") && countActiveAdmins() <= 1) {
            throw new ConflictException("At least one ACTIVE ADMIN must remain");
        }
        user.setStatus(status);
        if (status == UserStatus.ACTIVE) {
            user.setFailedLoginAttempts(0);
            user.setPasswordThrottleUntil(null);
        } else {
            // Locking an account should also kill any session already in flight, not just block
            // future logins.
            refreshTokenRepositoryPort.revokeAllForUser(id);
        }
        user.setUpdatedAt(Instant.now());
        User saved = userRepositoryPort.save(user);
        Long legacyId = appendAudit(id, "STATUS", beforeRoles, beforeRoles, beforeStatus, status);
        recordSuccess("ACCOUNT_STATUS_CHANGED", id, legacyId,
                f -> f.before("status", beforeStatus.name()).after("status", status.name(), "sessions_revoked", status != UserStatus.ACTIVE));
        log.info("Admin set user {} status to {}", saved.getEmail(), status);
        return saved;
    }

    @Override
    @Transactional
    public User updateRoles(UUID id, Set<String> roles) {
        acquireAdminMutationLock();
        User user = loadForUpdate(id);
        Set<String> beforeRoles = new HashSet<>(user.getRoles());
        Set<String> afterRoles = new HashSet<>(roles);
        if (user.getStatus() == UserStatus.ACTIVE
                && beforeRoles.contains("ADMIN")
                && !afterRoles.contains("ADMIN")
                && countActiveAdmins() <= 1) {
            throw new ConflictException("At least one ACTIVE ADMIN must remain");
        }
        user.setRoles(afterRoles);
        user.setUpdatedAt(Instant.now());
        User saved = userRepositoryPort.save(user);
        Long legacyId = appendAudit(id, "ROLES", beforeRoles, afterRoles, user.getStatus(), user.getStatus());
        recordSuccess("ROLE_CHANGED", id, legacyId,
                f -> f.before("roles", joinRoles(beforeRoles)).after("roles", joinRoles(afterRoles)));
        log.info("Admin set user {} roles to {}", saved.getEmail(), roles);
        return saved;
    }

    private void acquireAdminMutationLock() {
        if (jdbcTemplate != null) {
            jdbcTemplate.execute("SELECT pg_advisory_xact_lock(610265020)");
        }
    }

    private int countActiveAdmins() {
        if (jdbcTemplate == null) {
            return Integer.MAX_VALUE;
        }
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT u.id) FROM users u JOIN user_roles r ON r.user_id = u.id " +
                "WHERE u.status = 'ACTIVE' AND r.role = 'ADMIN'",
                Integer.class);
        return count == null ? 0 : count;
    }

    /** Writes the legacy admin_user_audit row (kept; BATCH-12B decides its fate) and returns its id so the new event can reference it. */
    private Long appendAudit(UUID targetId, String action, Set<String> beforeRoles,
                             Set<String> afterRoles, UserStatus beforeStatus, UserStatus afterStatus) {
        if (jdbcTemplate == null || !legacyWriterEnabled) {
            return null;
        }
        return jdbcTemplate.queryForObject(
                "INSERT INTO admin_user_audit " +
                "(actor_email, target_user_id, action, before_role_set, after_role_set, before_status, after_status, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id", Long.class,
                currentActorEmail(), targetId, action,
                beforeRoles.toString(), afterRoles.toString(),
                beforeStatus.name(), afterStatus.name(), Timestamp.from(Instant.now()));
    }

    /** Mandatory SUCCESS event, recorded in THIS business transaction: a rollback removes it together with the change. */
    private void recordSuccess(String action, UUID targetId, Long legacyId,
                               java.util.function.Consumer<com.ticketing.identity.audit.AuditFact.Builder> payload) {
        if (auditRecorder == null || actorResolver == null) {
            return;
        }
        com.ticketing.identity.audit.AuditActor actor = actorResolver.currentActor();
        var builder = com.ticketing.identity.audit.AuditFact.of(action, "SUCCESS", actor, "USER", targetId.toString());
        payload.accept(builder);
        builder.metadata("legacy_source", legacyId == null ? null : "admin_user_audit", "legacy_id", legacyId, "actor_id_source", actor.idSource());
        auditRecorder.recordInTransaction(builder.build());
    }

    static String joinRoles(Set<String> roles) {
        return String.join(",", new java.util.TreeSet<>(roles));
    }

    private String currentActorEmail() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            return jwt.getSubject();
        }
        return authentication == null ? null : authentication.getName();
    }
}
