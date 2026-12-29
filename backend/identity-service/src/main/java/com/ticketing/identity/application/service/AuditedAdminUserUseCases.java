package com.ticketing.identity.application.service;

import com.ticketing.identity.application.port.UpdateUserRolesUseCase;
import com.ticketing.identity.application.port.UpdateUserStatusUseCase;
import com.ticketing.identity.audit.AuditActorResolver;
import com.ticketing.identity.audit.AuditFact;
import com.ticketing.identity.audit.IdentityAuditRecorder;
import com.ticketing.identity.domain.exception.ConflictException;
import com.ticketing.identity.domain.exception.UserNotFoundException;
import com.ticketing.identity.domain.model.User;
import com.ticketing.identity.domain.model.UserStatus;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.UUID;

/**
 * Entry point of the admin mutations. Deliberately NOT transactional: the business transaction (and its SUCCESS audit event) lives in
 * {@link AdminUserApplicationService}; when it ends in a refusal or failure it has already rolled back and released its connection, and only then
 * is the DENIED/FAILURE fact written, in its own short transaction. No second connection is ever requested while the first is held.
 */
@Service
@Primary
public class AuditedAdminUserUseCases implements UpdateUserStatusUseCase, UpdateUserRolesUseCase {
    private static final Logger log = LoggerFactory.getLogger(AuditedAdminUserUseCases.class);

    private final AdminUserApplicationService delegate;
    private final IdentityAuditRecorder recorder;
    private final AuditActorResolver actors;
    private final MeterRegistry meters;

    public AuditedAdminUserUseCases(AdminUserApplicationService delegate, IdentityAuditRecorder recorder, AuditActorResolver actors, MeterRegistry meters) {
        this.delegate = delegate;
        this.recorder = recorder;
        this.actors = actors;
        this.meters = meters;
    }

    @Override
    public User updateStatus(UUID id, UserStatus status) {
        try {
            return delegate.updateStatus(id, status);
        } catch (RuntimeException e) {
            recordRefusal("ACCOUNT_STATUS_CHANGED", id, e);
            throw e;
        }
    }

    @Override
    public User updateRoles(UUID id, Set<String> roles) {
        try {
            return delegate.updateRoles(id, roles);
        } catch (RuntimeException e) {
            recordRefusal("ROLE_CHANGED", id, e);
            throw e;
        }
    }

    private void recordRefusal(String action, UUID target, RuntimeException cause) {
        try {
            String outcome = cause instanceof ConflictException ? "DENIED" : "FAILURE";
            String reason = cause instanceof ConflictException ? "LAST_ADMIN_PROTECTION"
                    : cause instanceof UserNotFoundException ? "TARGET_NOT_FOUND" : "UNEXPECTED_ERROR";
            var actor = actors.currentActor();
            recorder.recordDurably(AuditFact.of(action, outcome, actor, "USER", target.toString()).reason(reason)
                    .metadata("actor_id_source", actor.idSource()).build());
        } catch (RuntimeException auditFailure) {
            // never hide the business outcome behind an audit problem, but make it loud and countable
            meters.counter("audit_source_write_failures_total", "action", action).increment();
            log.error("Could not record the {} refusal audit event: {}", action, auditFailure.getClass().getSimpleName());
        }
    }
}
