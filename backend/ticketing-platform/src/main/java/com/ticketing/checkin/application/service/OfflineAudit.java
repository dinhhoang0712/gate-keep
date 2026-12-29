package com.ticketing.checkin.application.service;

import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditActor;
import com.ticketing.shared.domain.AuditFact;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * AE-OFF-* emission switch. The offline actions are not yet in the shared audit-contract catalog (the allowlist is fail-closed and a change to it
 * is a TL/Project Owner decision coordinated with SESSION-AUDIT), so emission is MANDATORY and ON by default now that the shared contract carries the AE-OFF delta
 * (TL Phase 06 ruling); {@code ticketing.checkin.offline.audit-enabled=false} exists only as a test switch and must not be set in a deployment profile. It is only a switch: when ON every fact goes through the normal
 * {@link AuditPort} (same transaction for SUCCESS/OBSERVED, own transaction for DENIED). There is no audit-only admission path.
 */
@Component
public class OfflineAudit {

    private final AuditPort audit;
    private final boolean enabled;

    public OfflineAudit(AuditPort audit, @Value("${ticketing.checkin.offline.audit-enabled:true}") boolean enabled) {
        this.audit = audit;
        this.enabled = enabled;
    }

    public AuditActor currentActor() {
        return audit.currentActor();
    }

    public void recordOnce(UUID id, AuditFact fact) {
        if (enabled) audit.recordOnce(id, fact);
    }

    public void recordOnceDurably(UUID id, AuditFact fact) {
        if (enabled) audit.recordOnceDurably(id, fact);
    }
}
