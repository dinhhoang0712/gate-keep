package com.ticketing.shared.web;

import com.ticketing.catalog.domain.exception.CouponAlreadyExistsException;
import com.ticketing.catalog.domain.exception.CouponNotFoundException;
import com.ticketing.catalog.domain.exception.EventNotFoundException;
import com.ticketing.catalog.domain.exception.EventNotOpenException;
import com.ticketing.catalog.domain.exception.InvalidEventChangeException;
import com.ticketing.catalog.domain.exception.InvalidTicketStatusTransitionException;
import com.ticketing.catalog.domain.exception.TicketNotFoundException;
import com.ticketing.catalog.domain.exception.TicketNotTransferableException;
import com.ticketing.catalog.domain.exception.TicketTypeNotFoundException;
import com.ticketing.catalog.domain.exception.TicketTypeSoldOutException;
import com.ticketing.checkin.domain.exception.DeviceNotFoundException;
import com.ticketing.payment.domain.exception.PaymentNotFoundException;
import com.ticketing.payment.domain.exception.PaymentNotRefundableException;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.web.error.ManagementForbiddenException;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Records DENIED audit events for management operations that a business or access rule refused. It wraps the controller's call, outside any
 * transaction: by the time the exception reaches here the use case's transaction has rolled back and released its connection, so the
 * denial is written in its own short transaction ({@link AuditPort#recordDurably}) and a second connection is never requested while the
 * first is held. Only refusals are recorded (access denied, state or eligibility rules, "not yours looks like missing"); input validation
 * errors (HTTP 400) and unexpected failures are not denials and pass through untouched. An audit failure is counted and logged and never
 * replaces the original refusal the caller receives.
 * <p>
 * Where the application deliberately answers 404 for "exists but you may not manage it" the reason code is NOT_FOUND_OR_NOT_PERMITTED:
 * the application does not distinguish the two, so neither can the audit event.
 */
@Component
public class AuditRefusals {
    private static final Logger log = LoggerFactory.getLogger(AuditRefusals.class);

    private final AuditPort audit;
    private final MeterRegistry meters;

    public AuditRefusals(AuditPort audit, MeterRegistry meters) {
        this.audit = audit;
        this.meters = meters;
    }

    public <T> T around(String action, String resourceType, Object resourceId, UUID scopeEventId, Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            String code = reasonCode(e);
            if (code != null) {
                record(action, resourceType, resourceId, scopeEventId, code);
            }
            throw e;
        }
    }

    public void around(String action, String resourceType, Object resourceId, UUID scopeEventId, Runnable call) {
        around(action, resourceType, resourceId, scopeEventId, () -> {
            call.run();
            return null;
        });
    }

    private void record(String action, String resourceType, Object resourceId, UUID scopeEventId, String code) {
        try {
            audit.recordDurably(AuditFact.of(action, "DENIED", audit.currentActor(), resourceType, resourceId).scope(scopeEventId).reason(code).build());
        } catch (RuntimeException auditFailure) {
            meters.counter("audit_source_write_failures_total", "action", action).increment();
            log.error("Could not record the {} refusal audit event: {}", action, auditFailure.getClass().getSimpleName());
        }
    }

    /** @return a closed reason code for a refusal, or null when the exception is not a denial. */
    static String reasonCode(RuntimeException e) {
        if (e instanceof TicketNotTransferableException t) {
            return t.getCode() != null && t.getCode().matches("[A-Z][A-Z0-9_]{1,63}") ? t.getCode() : "TRANSFER_NOT_ALLOWED";
        }
        if (e instanceof EventNotFoundException || e instanceof TicketNotFoundException || e instanceof TicketTypeNotFoundException
                || e instanceof CouponNotFoundException || e instanceof DeviceNotFoundException || e instanceof PaymentNotFoundException) {
            return "NOT_FOUND_OR_NOT_PERMITTED";
        }
        if (e instanceof ManagementForbiddenException) {
            return "FORBIDDEN";
        }
        if (e instanceof InvalidTicketStatusTransitionException) {
            return "INVALID_TRANSITION";
        }
        if (e instanceof InvalidEventChangeException || e instanceof EventNotOpenException) {
            return "INVALID_STATE";
        }
        if (e instanceof CouponAlreadyExistsException) {
            return "ALREADY_EXISTS";
        }
        if (e instanceof PaymentNotRefundableException) {
            return "NOT_ELIGIBLE";
        }
        if (e instanceof TicketTypeSoldOutException) {
            return "SOLD_OUT";
        }
        if (e instanceof com.ticketing.catalog.domain.exception.TooManyActiveReservationsException) {
            return "ACTIVE_RESERVATION_LIMIT";
        }
        if (e instanceof com.ticketing.catalog.domain.exception.EmailNotVerifiedException) {
            return "EMAIL_NOT_VERIFIED";
        }
        return null;
    }
}
