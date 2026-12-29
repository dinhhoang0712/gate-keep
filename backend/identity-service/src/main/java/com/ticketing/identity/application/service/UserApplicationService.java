package com.ticketing.identity.application.service;

import com.ticketing.identity.application.port.AccessTokenIssuerPort;
import com.ticketing.identity.application.port.AuthTokens;
import com.ticketing.identity.application.port.ForgotPasswordUseCase;
import com.ticketing.identity.application.port.GetUserByEmailUseCase;
import com.ticketing.identity.application.port.IssuedAccessToken;
import com.ticketing.identity.application.port.LoginCommand;
import com.ticketing.identity.application.port.LoginUseCase;
import com.ticketing.identity.application.port.LogoutUseCase;
import com.ticketing.identity.application.port.OutboxEventPublisherPort;
import com.ticketing.identity.application.port.RefreshAccessTokenUseCase;
import com.ticketing.identity.application.port.RefreshTokenRepositoryPort;
import com.ticketing.identity.application.port.RegisterUserCommand;
import com.ticketing.identity.application.port.RegisterUserUseCase;
import com.ticketing.identity.application.port.RequestEmailVerificationUseCase;
import com.ticketing.identity.application.port.ResetPasswordUseCase;
import com.ticketing.identity.application.port.TokenHashingPort;
import com.ticketing.identity.application.port.UserRepositoryPort;
import com.ticketing.identity.application.port.UserTokenRepositoryPort;
import com.ticketing.identity.application.port.VerifyEmailUseCase;
import com.ticketing.identity.domain.exception.AccountLockedException;
import com.ticketing.identity.domain.exception.EmailAlreadyRegisteredException;
import com.ticketing.identity.domain.exception.InvalidCredentialsException;
import com.ticketing.identity.domain.exception.InvalidRefreshTokenException;
import com.ticketing.identity.domain.exception.InvalidTokenException;
import com.ticketing.identity.domain.exception.TooManyRequestsException;
import com.ticketing.identity.domain.exception.UserNotFoundException;
import com.ticketing.identity.domain.model.RefreshToken;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;
import com.ticketing.identity.domain.model.UserToken;
import com.ticketing.identity.domain.model.UserTokenType;
import com.ticketing.identity.infrastructure.messaging.dto.EmailVerificationRequestedEvent;
import com.ticketing.identity.infrastructure.messaging.dto.PasswordResetRequestedEvent;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Implements every account-lifecycle / authentication use case: register, login (with failed-
 * attempt lockout), refresh-token rotation, logout, self email-verification and forgot/reset
 * password. Depends only on output ports (repositories, the JWT issuer, the outbox publisher,
 * token hashing) - never on a JPA repository or the Kafka template directly, matching the
 * hexagonal style used across every other service in this repo (e.g.
 * payment.application.service.PaymentApplicationService).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UserApplicationService implements
        RegisterUserUseCase, LoginUseCase, RefreshAccessTokenUseCase, LogoutUseCase,
        GetUserByEmailUseCase, RequestEmailVerificationUseCase, VerifyEmailUseCase,
        ForgotPasswordUseCase, ResetPasswordUseCase {

    private static final String ROLE_USER = "USER";
    private static final Duration EMAIL_VERIFICATION_TTL = Duration.ofHours(24);
    private static final Duration PASSWORD_RESET_TTL = Duration.ofHours(1);

    private final UserRepositoryPort userRepositoryPort;
    private final RefreshTokenRepositoryPort refreshTokenRepositoryPort;
    private final UserTokenRepositoryPort userTokenRepositoryPort;
    private final OutboxEventPublisherPort outboxEventPublisherPort;
    private final AccessTokenIssuerPort accessTokenIssuerPort;
    private final TokenHashingPort tokenHashingPort;
    private final com.ticketing.identity.application.port.TokenSealerPort tokenSealerPort;
    private final PasswordEncoder passwordEncoder;
    private final AccountLockoutRecorder accountLockoutRecorder;

    /** Null only in plain unit tests (the Spring wiring test asserts it is present in the application context). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.ticketing.identity.audit.IdentityAuditRecorder auditRecorder;

    @Value("${security.jwt.refresh-token-ttl-seconds}")
    private long refreshTokenTtlSeconds;

    @Value("${kafka.topic.email-verification-requested}")
    private String emailVerificationTopic;

    @Value("${kafka.topic.password-reset-requested}")
    private String passwordResetTopic;

    @Override
    @Transactional
    public User register(RegisterUserCommand command) {
        ValidationPolicy.validatePassword(command.rawPassword());
        String fullName = ValidationPolicy.normalizeFullName(command.fullName());
        String email = ValidationPolicy.normalizeEmail(command.email());
        if (userRepositoryPort.existsByEmail(email)) {
            throw new EmailAlreadyRegisteredException("An account with this email already exists");
        }

        Instant now = Instant.now();
        User user = User.builder()
                .id(UUID.randomUUID())
                .email(email)
                .passwordHash(passwordEncoder.encode(command.rawPassword()))
                .fullName(fullName)
                .roles(new HashSet<>(Set.of(ROLE_USER)))
                .status(UserStatus.ACTIVE)
                .failedLoginAttempts(0)
                .emailVerified(false)
                .createdAt(now)
                .updatedAt(now)
                .build();

        User saved = userRepositoryPort.save(user);
        issueEmailVerificationToken(saved);
        recordInTx(com.ticketing.identity.audit.AuditFact.of("USER_REGISTERED", "SUCCESS", selfActor(saved), "USER", saved.getId().toString())
                .after("status", saved.getStatus().name(), "roles", String.join(",", new java.util.TreeSet<>(saved.getRoles())), "email_verified", saved.isEmailVerified()).build());
        log.info("Registered new user id={} email={}", saved.getId(), saved.getEmail());
        return saved;
    }

    /**
     * Deliberately NOT one outer transaction: a failed password is recorded by AccountLockoutRecorder in its own
     * REQUIRES_NEW transaction (and behind a global advisory lock). With an outer transaction every concurrent bad
     * login would hold one pooled connection while waiting for a second, so a burst of as many bad logins as the
     * pool size deadlocks the pool until the connection timeout (HTTP 500). Each repository call below is its own
     * short transaction instead; the success path only resets counters and inserts one refresh token.
     */
    @Override
    public AuthTokens login(LoginCommand command) {
        String email = normalizeEmail(command.email());
        User user = userRepositoryPort.findByEmail(email)
                .orElseThrow(() -> new com.ticketing.identity.domain.exception.UnknownAccountException("Invalid email or password"));

        Instant now = Instant.now();
        if (accountLockoutRecorder.hasActiveThrottle(user, now)) {
            throw new TooManyRequestsException(
                    "Too many password attempts",
                    accountLockoutRecorder.retryAfterSeconds(user, now), user.getId(), false);
        }
        if (user.getPasswordThrottleUntil() != null && !user.getPasswordThrottleUntil().isAfter(now)) {
            user.setPasswordThrottleUntil(null);
            user.setFailedLoginAttempts(0);
            user.setUpdatedAt(now);
            user = userRepositoryPort.save(user);
        }

        if (user.isLocked()) {
            throw new AccountLockedException("This account is locked due to too many failed login attempts", user.getId(), false);
        }

        if (!passwordEncoder.matches(command.rawPassword(), user.getPasswordHash())) {
            // Recorded in its own transaction (see AccountLockoutRecorder's Javadoc) - this
            // method's own transaction is about to roll back along with the exception below.
            AccountLockoutRecorder.FailureOutcome outcome =
                    accountLockoutRecorder.recordFailedAttemptResult(user.getId());
            if (outcome == AccountLockoutRecorder.FailureOutcome.FINAL_ADMIN_THROTTLED) {
                throw new TooManyRequestsException(
                        "Too many password attempts",
                        900, user.getId(), true);
            }
            if (outcome == AccountLockoutRecorder.FailureOutcome.LOCKED) {
                throw new AccountLockedException("This account is locked due to too many failed login attempts", user.getId(), true);
            }
            throw new InvalidCredentialsException("Invalid email or password");
        }

        // Success tail = ONE short transaction on ONE connection: counter reset / hash upgrade, the refresh-token (session) row and the mandatory
        // LOGIN SUCCESS source event commit together. The tokens are returned only after that commit; if the audit event cannot be created the
        // whole tail rolls back, so no committed session exists without its evidence. Nothing here asks for a second connection.
        final User authenticated = user;
        AuthTokens tokens = inLoginTransaction(() -> {
            User current = authenticated;
            if (current.getFailedLoginAttempts() > 0 || current.getPasswordThrottleUntil() != null) {
                current.setFailedLoginAttempts(0);
                current.setPasswordThrottleUntil(null);
                current.setUpdatedAt(Instant.now());
                current = userRepositoryPort.save(current);
            }
            if (current.getPasswordHash() == null || !current.getPasswordHash().startsWith("{argon2}")) {
                current.setPasswordHash(passwordEncoder.encode(command.rawPassword()));
                current.setUpdatedAt(Instant.now());
                current = userRepositoryPort.save(current);
            }
            AuthTokens issued = issueAuthTokens(current);
            recordInTx(com.ticketing.identity.audit.AuditFact.of("LOGIN", "SUCCESS", selfActor(current), "USER", current.getId().toString())
                    .metadata("auth_method", "PASSWORD").build());
            return issued;
        });
        log.info("User {} logged in", authenticated.getEmail());
        return tokens;
    }

    /** Null only in plain unit tests, which then run the work directly. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    private <T> T inLoginTransaction(java.util.function.Supplier<T> work) {
        if (transactionManager == null) {
            return work.get();
        }
        return new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    @Override
    @Transactional
    public AuthTokens refresh(String rawRefreshToken) {
        RefreshToken existing = refreshTokenRepositoryPort.findByTokenHash(tokenHashingPort.hash(rawRefreshToken))
                .filter(rt -> rt.isActive(Instant.now()))
                .orElseThrow(() -> new InvalidRefreshTokenException("Refresh token is invalid or expired"));

        User user = userRepositoryPort.findById(existing.getUserId())
                .orElseThrow(() -> new InvalidRefreshTokenException("Refresh token is invalid or expired"));

        if (user.isLocked()) {
            throw new AccountLockedException("This account is locked due to too many failed login attempts", user.getId(), false);
        }

        // Rotation: the presented refresh token is revoked as part of the exchange, so it can
        // only ever be redeemed once - a stolen-and-replayed token fails on its second use.
        existing.setRevokedAt(Instant.now());
        refreshTokenRepositoryPort.save(existing);

        AuthTokens issued = issueAuthTokens(user);
        recordInTx(com.ticketing.identity.audit.AuditFact.of("TOKEN_REFRESHED", "SUCCESS",
                com.ticketing.identity.audit.AuditActor.user(user.getId(), null, "REFRESH_TOKEN"), "USER", user.getId().toString())
                .metadata("auth_method", "REFRESH_TOKEN").build());
        return issued;
    }

    @Override
    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenRepositoryPort.findByTokenHash(tokenHashingPort.hash(rawRefreshToken))
                .filter(rt -> rt.getRevokedAt() == null)
                .ifPresent(rt -> {
                    rt.setRevokedAt(Instant.now());
                    refreshTokenRepositoryPort.save(rt);
                    recordInTx(com.ticketing.identity.audit.AuditFact.of("REFRESH_TOKEN_REVOKED", "SUCCESS",
                            com.ticketing.identity.audit.AuditActor.user(rt.getUserId(), null, "SELF"), "USER", rt.getUserId().toString())
                            .after("revoked", true).metadata("reason", "LOGOUT").build());
                });
    }

    @Override
    public User getByEmail(String email) {
        return userRepositoryPort.findByEmail(normalizeEmail(email))
                .orElseThrow(() -> new UserNotFoundException("No such user"));
    }

    @Override
    @Transactional
    public void requestVerification(String email) {
        userRepositoryPort.findByEmail(normalizeEmail(email))
                .filter(user -> !user.isEmailVerified())
                .ifPresent(user -> {
                    issueEmailVerificationToken(user);
                    recordInTx(com.ticketing.identity.audit.AuditFact.of("EMAIL_VERIFICATION_REQUESTED", "SUCCESS", selfActor(user), "USER", user.getId().toString()).build());
                });
    }

    @Override
    @Transactional
    public void verify(String rawToken) {
        UserToken token = userTokenRepositoryPort
                .findByTokenHashAndType(tokenHashingPort.hash(rawToken), UserTokenType.EMAIL_VERIFICATION)
                .filter(t -> t.isUsable(Instant.now()))
                .orElseThrow(() -> new InvalidTokenException("Verification link is invalid or expired"));

        User user = userRepositoryPort.findById(token.getUserId())
                .orElseThrow(() -> new InvalidTokenException("Verification link is invalid or expired"));

        token.setUsedAt(Instant.now());
        userTokenRepositoryPort.save(token);

        boolean wasVerified = user.isEmailVerified();
        user.setEmailVerified(true);
        user.setUpdatedAt(Instant.now());
        userRepositoryPort.save(user);
        recordInTx(com.ticketing.identity.audit.AuditFact.of("EMAIL_VERIFIED", "SUCCESS", selfActor(user), "USER", user.getId().toString())
                .before("email_verified", wasVerified).after("email_verified", true).build());

        log.info("User {} verified their email", user.getEmail());
    }

    @Override
    @Transactional
    public void requestReset(String email) {
        // No exception/branch on "no such user": this endpoint must return the exact same
        // outcome either way, or it becomes an oracle for enumerating registered emails.
        userRepositoryPort.findByEmail(normalizeEmail(email)).ifPresent(user -> {
            userTokenRepositoryPort.invalidateAllForUser(user.getId(), UserTokenType.PASSWORD_RESET);

            String rawToken = tokenHashingPort.generateRawToken();
            Instant now = Instant.now();
            UserToken token = UserToken.builder()
                    .id(UUID.randomUUID())
                    .userId(user.getId())
                    .tokenHash(tokenHashingPort.hash(rawToken))
                    .type(UserTokenType.PASSWORD_RESET)
                    .expiresAt(now.plus(PASSWORD_RESET_TTL))
                    .createdAt(now)
                    .build();
            userTokenRepositoryPort.save(token);

            UUID eventId = UUID.randomUUID();
            outboxEventPublisherPort.publish(user.getId().toString(), "password-reset-requested", passwordResetTopic,
                    new PasswordResetRequestedEvent(eventId, user.getEmail(), user.getFullName(), null,
                            tokenSealerPort.seal("PASSWORD_RESET", eventId.toString(), user.getEmail(), rawToken)));

            recordInTx(com.ticketing.identity.audit.AuditFact.of("PASSWORD_RESET_REQUESTED", "SUCCESS",
                    com.ticketing.identity.audit.AuditActor.unauthenticated(), "USER", user.getId().toString())
                    .metadata("reset_window_seconds", PASSWORD_RESET_TTL.toSeconds()).build());
            log.info("Password reset requested for user {}", user.getEmail());
        });
    }

    @Override
    @Transactional
    public void reset(String rawToken, String newPassword) {
        ValidationPolicy.validatePassword(newPassword);
        UserToken token = userTokenRepositoryPort
                .findByTokenHashAndType(tokenHashingPort.hash(rawToken), UserTokenType.PASSWORD_RESET)
                .filter(t -> t.isUsable(Instant.now()))
                .orElseThrow(() -> new InvalidTokenException("Password reset link is invalid or expired"));

        User user = userRepositoryPort.findById(token.getUserId())
                .orElseThrow(() -> new InvalidTokenException("Password reset link is invalid or expired"));

        token.setUsedAt(Instant.now());
        userTokenRepositoryPort.save(token);

        UserStatus statusBefore = user.getStatus();
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        // Proving control of the account's email this way is exactly the signal an admin unlock
        // would otherwise require, so this also clears a LOCKED status and the attempt counter.
        user.setFailedLoginAttempts(0);
        user.setPasswordThrottleUntil(null);
        user.setStatus(UserStatus.ACTIVE);
        user.setUpdatedAt(Instant.now());
        userRepositoryPort.save(user);

        refreshTokenRepositoryPort.revokeAllForUser(user.getId());
        recordInTx(com.ticketing.identity.audit.AuditFact.of("PASSWORD_RESET_COMPLETED", "SUCCESS", selfActor(user), "USER", user.getId().toString())
                .before("status", statusBefore.name()).after("status", UserStatus.ACTIVE.name(), "sessions_revoked", true).build());

        log.info("Password reset completed for user {}", user.getEmail());
    }

    private void issueEmailVerificationToken(User user) {
        userTokenRepositoryPort.invalidateAllForUser(user.getId(), UserTokenType.EMAIL_VERIFICATION);

        String rawToken = tokenHashingPort.generateRawToken();
        Instant now = Instant.now();
        UserToken token = UserToken.builder()
                .id(UUID.randomUUID())
                .userId(user.getId())
                .tokenHash(tokenHashingPort.hash(rawToken))
                .type(UserTokenType.EMAIL_VERIFICATION)
                .expiresAt(now.plus(EMAIL_VERIFICATION_TTL))
                .createdAt(now)
                .build();
        userTokenRepositoryPort.save(token);

        UUID eventId = UUID.randomUUID();
        outboxEventPublisherPort.publish(user.getId().toString(), "email-verification-requested", emailVerificationTopic,
                new EmailVerificationRequestedEvent(eventId, user.getEmail(), user.getFullName(), null,
                        tokenSealerPort.seal("EMAIL_VERIFICATION", eventId.toString(), user.getEmail(), rawToken)));
    }

    private AuthTokens issueAuthTokens(User user) {
        IssuedAccessToken accessToken = accessTokenIssuerPort.issue(user);

        String rawRefreshToken = tokenHashingPort.generateRawToken();
        Instant now = Instant.now();
        RefreshToken refreshToken = RefreshToken.builder()
                .id(UUID.randomUUID())
                .userId(user.getId())
                .tokenHash(tokenHashingPort.hash(rawRefreshToken))
                .expiresAt(now.plusSeconds(refreshTokenTtlSeconds))
                .createdAt(now)
                .build();
        refreshTokenRepositoryPort.save(refreshToken);

        return new AuthTokens(accessToken.token(), "Bearer", accessToken.expiresInSeconds(),
                rawRefreshToken, refreshTokenTtlSeconds);
    }

    private static com.ticketing.identity.audit.AuditActor selfActor(User user) {
        return com.ticketing.identity.audit.AuditActor.user(user.getId(), user.getRoles(), "SELF");
    }

    /** Mandatory/supplementary SUCCESS fact inside the caller's business transaction (a rollback removes it with the change). */
    private void recordInTx(com.ticketing.identity.audit.AuditFact fact) {
        if (auditRecorder != null) {
            auditRecorder.recordInTransaction(fact);
        }
    }

    /** For methods that deliberately run without a transaction. */
    private void recordDurably(com.ticketing.identity.audit.AuditFact fact) {
        if (auditRecorder != null) {
            auditRecorder.recordDurably(fact);
        }
    }

    private static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
