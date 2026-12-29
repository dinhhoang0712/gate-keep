package com.ticketing.identity.application.service;

import com.ticketing.identity.application.port.AuthTokens;
import com.ticketing.identity.application.port.LoginCommand;
import com.ticketing.identity.application.port.LoginUseCase;
import com.ticketing.identity.application.port.RefreshAccessTokenUseCase;
import com.ticketing.identity.application.port.RegisterUserCommand;
import com.ticketing.identity.application.port.RegisterUserUseCase;
import com.ticketing.identity.domain.exception.EmailAlreadyRegisteredException;
import com.ticketing.identity.domain.exception.InvalidRefreshTokenException;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.application.port.ResetPasswordUseCase;
import com.ticketing.identity.application.port.VerifyEmailUseCase;
import com.ticketing.identity.audit.AuditActor;
import com.ticketing.identity.audit.AuditFact;
import com.ticketing.identity.audit.IdentityAuditRecorder;
import com.ticketing.identity.audit.AnonymousDenialBudget;
import com.ticketing.identity.domain.exception.AccountLockedException;
import com.ticketing.identity.domain.exception.InvalidRequestException;
import com.ticketing.identity.domain.exception.TooManyRequestsException;
import com.ticketing.identity.domain.exception.UnknownAccountException;
import com.ticketing.identity.domain.exception.InvalidCredentialsException;
import com.ticketing.identity.domain.exception.InvalidTokenException;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

/** Non-transactional entry for the token flows whose failures need a durable audit fact written after the business transaction has rolled back. */
@Service
@Primary
public class AuditedUserUseCases implements ResetPasswordUseCase, VerifyEmailUseCase, LoginUseCase, RegisterUserUseCase, RefreshAccessTokenUseCase {
    private static final Logger log = LoggerFactory.getLogger(AuditedUserUseCases.class);

    private final UserApplicationService delegate;
    private final IdentityAuditRecorder recorder;
    private final MeterRegistry meters;
    private final AnonymousDenialBudget denials;

    public AuditedUserUseCases(UserApplicationService delegate, IdentityAuditRecorder recorder, MeterRegistry meters, AnonymousDenialBudget denials) {
        this.delegate = delegate;
        this.recorder = recorder;
        this.meters = meters;
        this.denials = denials;
    }

    /**
     * Login refusals that are NOT part of a state change. The caller is always recorded as UNAUTHENTICATED; the target account id appears only as
     * the resource and only when the server itself resolved the account by its lookup, never as the actor. An unknown email records a null resource and
     * no email text, and the HTTP response stays identical to a wrong password (no account enumeration). Refusals whose code path already wrote its own
     * event atomically (wrong password counter, lockout, final-admin throttle) are not recorded a second time.
     */
    @Override
    public AuthTokens login(LoginCommand command) {
        try {
            return delegate.login(command);
        } catch (UnknownAccountException e) {
            deny("UNKNOWN_ACCOUNT", null);
            throw e;
        } catch (AccountLockedException e) {
            if (!e.isAlreadyAudited()) {
                deny("ACCOUNT_LOCKED", e.getUserId());
            }
            throw e;
        } catch (TooManyRequestsException e) {
            if (!e.isAlreadyAudited()) {
                deny("ACCOUNT_THROTTLED", e.getUserId());
            }
            throw e;
        } catch (InvalidCredentialsException e) {
            throw e; // wrong password: already recorded with the failed-attempt counter in AccountLockoutRecorder
        }
    }

    /** USER_REGISTERED is MANDATORY: its refusals are recorded individually (bounded by the registration rate limit), never through the anonymous budget. */
    @Override
    public User register(RegisterUserCommand command) {
        try {
            return delegate.register(command);
        } catch (EmailAlreadyRegisteredException e) {
            recordMandatoryDenial("USER_REGISTERED", "EMAIL_ALREADY_REGISTERED");
            throw e;
        } catch (InvalidRequestException e) {
            recordMandatoryDenial("USER_REGISTERED", "PASSWORD_POLICY");
            throw e;
        }
    }

    /** TOKEN_REFRESHED denials are SUPPLEMENTARY anonymous traffic: bounded by the anonymous denial budget. */
    @Override
    public AuthTokens refresh(String rawRefreshToken) {
        try {
            return delegate.refresh(rawRefreshToken);
        } catch (InvalidRefreshTokenException e) {
            denials.recordDenied(AuditFact.of("TOKEN_REFRESHED", "DENIED", AuditActor.unauthenticated(), "USER", null)
                    .reason("INVALID_REFRESH_TOKEN").metadata("auth_method", "REFRESH_TOKEN").build());
            throw e;
        } catch (AccountLockedException e) {
            denials.recordDenied(AuditFact.of("TOKEN_REFRESHED", "DENIED", AuditActor.unauthenticated(), "USER", e.getUserId() == null ? null : e.getUserId().toString())
                    .reason("ACCOUNT_LOCKED").metadata("auth_method", "REFRESH_TOKEN").build());
            throw e;
        }
    }

    private void recordMandatoryDenial(String action, String reason) {
        try {
            recorder.recordDurably(AuditFact.of(action, "DENIED", AuditActor.unauthenticated(), "USER", null).reason(reason).build());
        } catch (RuntimeException auditFailure) {
            meters.counter("audit_source_write_failures_total", "action", action).increment();
            log.error("Could not record the {} denial audit event: {}", action, auditFailure.getClass().getSimpleName());
        }
    }

    private void deny(String reason, java.util.UUID account) {
        denials.recordDenied(AuditFact.of("LOGIN", "DENIED", AuditActor.unauthenticated(), "USER", account == null ? null : account.toString())
                .reason(reason).metadata("auth_method", "PASSWORD").build());
    }

    @Override
    public void reset(String rawToken, String newPassword) {
        try {
            delegate.reset(rawToken, newPassword);
        } catch (InvalidTokenException e) {
            recordFailure("PASSWORD_RESET_COMPLETED", "INVALID_TOKEN");
            throw e;
        } catch (InvalidRequestException e) {
            recordFailure("PASSWORD_RESET_COMPLETED", "PASSWORD_POLICY");
            throw e;
        }
    }

    @Override
    public void verify(String rawToken) {
        try {
            delegate.verify(rawToken);
        } catch (InvalidTokenException e) {
            recordFailure("EMAIL_VERIFIED", "INVALID_TOKEN");
            throw e;
        }
    }

    private void recordFailure(String action, String reason) {
        try {
            recorder.recordDurably(AuditFact.of(action, "FAILURE", AuditActor.unauthenticated(), "USER", null).reason(reason).build());
        } catch (RuntimeException auditFailure) {
            meters.counter("audit_source_write_failures_total", "action", action).increment();
            log.error("Could not record the {} failure audit event: {}", action, auditFailure.getClass().getSimpleName());
        }
    }
}
