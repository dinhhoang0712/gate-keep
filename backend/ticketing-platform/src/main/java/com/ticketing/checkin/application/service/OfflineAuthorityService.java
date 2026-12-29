package com.ticketing.checkin.application.service;

import com.ticketing.checkin.application.port.OfflineAuthorityPort;
import com.ticketing.checkin.application.port.OfflineAuthorityPort.Designation;
import com.ticketing.checkin.application.port.OfflineAuthorityPort.Snapshot;
import com.ticketing.checkin.domain.exception.OfflineAuthorityException;
import com.ticketing.checkin.domain.model.OfflineAuthorityState;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

import static com.ticketing.checkin.domain.exception.OfflineAuthorityException.*;

/**
 * Offline authority lifecycle (BATCH-08 WP: authority, designation/handover, snapshot). Every mutating operation first takes the event admission
 * gate EXCLUSIVELY (D-B08-18): refund claim, transfer, manual void and scans hold it SHARED, so a designation or snapshot never interleaves with a
 * financial protection decision. It fails closed when the gate mode is {@code off} (F8-22) instead of silently running unserialised.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class OfflineAuthorityService {

    private final OfflineAuthorityPort port;
    private final Clock clock;
    private final OfflineAudit audit;

    /** GRANTED with the next epoch. One non-CLOSED designation per event; a new device may be designated only after CLOSED (handover). */
    public Designation designate(UUID eventId, UUID deviceId, String actor) {
        requireGate();
        String eventStatus = port.lockEventForOfflineAuthority(eventId)
                .orElseThrow(() -> new OfflineAuthorityException(EVENT_NOT_ELIGIBLE, "Event not found"));
        if (!"PUBLISHED".equals(eventStatus)) {
            throw new OfflineAuthorityException(EVENT_NOT_ELIGIBLE, "Event is not open for offline check-in authority");
        }
        var device = port.lockDevice(deviceId).orElseThrow(() -> new OfflineAuthorityException(DEVICE_NOT_ELIGIBLE, "Device not found"));
        if (!"ACTIVE".equals(device.status()) || !eventId.equals(device.eventId())) {
            throw new OfflineAuthorityException(DEVICE_NOT_ELIGIBLE, "Device must be ACTIVE and registered for this event");
        }
        if (port.hasOpenDesignation(eventId)) {
            throw new OfflineAuthorityException(AUTHORITY_EXISTS, "A non-closed offline authority already exists for this event");
        }
        Designation granted = port.insertGranted(eventId, deviceId, port.nextEpoch(eventId), actor, clock.instant());
        // AE-OFF-001: same transaction as the designation row; last statement so the business lock order is unchanged.
        audit.recordOnce(AuditIds.transition("OFFLINE_DESIGNATION", granted.designationId(), "DESIGNATED"),
                AuditFact.success("OFFLINE_AUTHORITY_DESIGNATED", audit.currentActor(), "OFFLINE_DESIGNATION", granted.designationId()).scope(eventId)
                        .after("state", granted.state().name(), "epoch", granted.epoch()).metadata("device_id", deviceId).build());
        return granted;
    }

    @Transactional(readOnly = true)
    public OfflineAuthorityPort.DesignationPage list(UUID eventId, OfflineAuthorityState state, int page, int size) {
        return port.list(eventId, state, page, size);
    }

    /** GRANTED -> ACTIVE and the first deny-list snapshot, atomically, under the gate. */
    public Snapshot activate(UUID designationId) {
        requireGate();
        // Lock order G -> L1 -> designation row: the event is learned from an unlocked read, then the state is re-read under the locks.
        port.lockEventForOfflineAuthority(port.find(designationId).orElseThrow(() -> new OfflineAuthorityException(NOT_FOUND, "Designation not found")).eventId());
        Designation current = port.findForUpdate(designationId).orElseThrow();
        require(current, OfflineAuthorityState.ACTIVE);
        port.updateState(designationId, OfflineAuthorityState.ACTIVE, clock.instant());
        stateChanged(current, OfflineAuthorityState.ACTIVE, "ACTIVATED");
        return snapshotCreated(current, port.createSnapshot(designationId, current.eventId(), clock.instant()));
    }

    /** A later snapshot version for an ACTIVE authority (refresh); same gate, so it is a consistent cut. */
    public Snapshot refreshSnapshot(UUID designationId) {
        requireGate();
        port.lockEventForOfflineAuthority(port.find(designationId).orElseThrow(() -> new OfflineAuthorityException(NOT_FOUND, "Designation not found")).eventId());
        Designation current = port.findForUpdate(designationId).orElseThrow();
        if (current.state() != OfflineAuthorityState.ACTIVE) {
            throw new OfflineAuthorityException(FORBIDDEN_TRANSITION, "Snapshots are only produced for an ACTIVE authority");
        }
        return snapshotCreated(current, port.createSnapshot(designationId, current.eventId(), clock.instant()));
    }

    public Designation revoke(UUID designationId) {
        return move(designationId, OfflineAuthorityState.REVOKED);
    }

    public Designation expire(UUID designationId) {
        return move(designationId, OfflineAuthorityState.EXPIRED);
    }

    /** REVOKED/EXPIRED -> CLOSED. E1 (closing synchronisation) gives RECONCILED, E2 (operator cessation) gives CESSATION; neither proves tickets unused. */
    public Designation close(UUID designationId, String evidenceKind, String evidenceRef, String actor) {
        if (!"E1".equals(evidenceKind) && !"E2".equals(evidenceKind) || evidenceRef == null || evidenceRef.isBlank()) {
            throw new OfflineAuthorityException(EVIDENCE_REQUIRED, "Closing needs evidence E1 or E2 with a reference");
        }
        Designation current = port.findForUpdate(designationId).orElseThrow(() -> new OfflineAuthorityException(NOT_FOUND, "Designation not found"));
        require(current, OfflineAuthorityState.CLOSED);
        if ("E1".equals(evidenceKind)) {
            // E1 = the device itself finished a closing synchronisation with every item acknowledged and no gaps. An operator's word, a revoked
            // device (it can no longer synchronise) or a designation that never had such a batch cannot produce it: those are E2 (cessation).
            if (!port.hasCloseCandidateBatch(designationId)) {
                throw new OfflineAuthorityException(EVIDENCE_REQUIRED, "E1 needs a fully acknowledged closing synchronisation of this authority");
            }
            if (!"ACTIVE".equals(port.deviceStatusOf(designationId).orElse(""))) {
                throw new OfflineAuthorityException(EVIDENCE_REQUIRED, "E1 is not available for a revoked device; use E2 after reviewing the recovered observations");
            }
        }
        Designation closed = port.close(designationId, "E1".equals(evidenceKind) ? "RECONCILED" : "CESSATION", evidenceKind, evidenceRef, actor, clock.instant());
        // AE-OFF-003: the free-text evidence reference is NOT copied (it may contain personal data); only a short digest of it.
        audit.recordOnce(AuditIds.transition("OFFLINE_DESIGNATION", designationId, "CLOSED"),
                AuditFact.success("OFFLINE_AUTHORITY_CLOSED", audit.currentActor(), "OFFLINE_DESIGNATION", designationId).scope(current.eventId())
                        .before("state", current.state().name()).after("state", "CLOSED", "resolution", closed.resolution())
                        .metadata("device_id", current.deviceId(), "evidence_kind", evidenceKind, "evidence_ref_digest", digest16(evidenceRef)).build());
        return closed;
    }

    private Designation move(UUID designationId, OfflineAuthorityState target) {
        Designation current = port.findForUpdate(designationId).orElseThrow(() -> new OfflineAuthorityException(NOT_FOUND, "Designation not found"));
        require(current, target);
        Designation updated = port.updateState(designationId, target, clock.instant());
        stateChanged(current, target, target.name());
        return updated;
    }

    /** AE-OFF-002 (same transaction as the state change). */
    private void stateChanged(Designation before, OfflineAuthorityState after, String reason) {
        audit.recordOnce(AuditIds.transition("OFFLINE_DESIGNATION", before.designationId(), "STATE_" + after.name()),
                AuditFact.success("OFFLINE_AUTHORITY_STATE_CHANGED", audit.currentActor(), "OFFLINE_DESIGNATION", before.designationId()).scope(before.eventId())
                        .before("state", before.state().name()).after("state", after.name(), "epoch", before.epoch()).metadata("device_id", before.deviceId(), "reason", reason).build());
    }

    /** AE-OFF-004: the cut itself (version, size, digest); the deny list is never copied into the audit payload. */
    private Snapshot snapshotCreated(Designation d, Snapshot snapshot) {
        audit.recordOnce(AuditIds.transition("OFFLINE_SNAPSHOT", snapshot.snapshotId(), "CREATED"),
                AuditFact.success("OFFLINE_SNAPSHOT_CREATED", audit.currentActor(), "OFFLINE_SNAPSHOT", snapshot.snapshotId()).scope(d.eventId())
                        .after("version", snapshot.version(), "denied_count", snapshot.deniedCount()).metadata("designation_id", d.designationId(), "deny_digest", snapshot.denyDigest()).build());
        return snapshot;
    }

    private void require(Designation current, OfflineAuthorityState target) {
        if (!current.state().canTransitionTo(target)) {
            throw new OfflineAuthorityException(FORBIDDEN_TRANSITION, "Transition " + current.state() + " -> " + target + " is not allowed");
        }
    }

    private static String digest16(String s) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8))).substring(0, 16);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void requireGate() {
        if (!port.gateProvidesLocking()) {
            throw new OfflineAuthorityException(GATE_DISABLED, "Offline authority requires the event admission gate; it is disabled in this environment");
        }
    }
}
