package com.ticketing.checkin.application.service;

import com.ticketing.checkin.application.port.CheckinRecordRepositoryPort;
import com.ticketing.checkin.application.port.DeviceRepositoryPort;
import com.ticketing.checkin.application.port.OfflineAuthorityPort;
import com.ticketing.checkin.application.port.OfflineAuthorityPort.Designation;
import com.ticketing.checkin.application.port.OfflineSyncPort;
import com.ticketing.checkin.application.port.OfflineSyncPort.NewObservation;
import com.ticketing.checkin.application.port.OfflineSyncPort.Observation;
import com.ticketing.checkin.application.port.SubmitCheckinCommand;
import com.ticketing.checkin.application.port.SubmitCheckinUseCase;
import com.ticketing.checkin.domain.exception.CheckinRequestConflictException;
import com.ticketing.checkin.domain.exception.OfflineSyncException;
import com.ticketing.checkin.domain.model.CheckinDevice;
import com.ticketing.checkin.domain.model.CheckinOutcome;
import com.ticketing.checkin.domain.model.CheckinRecord;
import com.ticketing.checkin.domain.model.DeviceStatus;
import com.ticketing.checkin.domain.model.OfflineAuthorityState;
import com.ticketing.checkin.infrastructure.security.ApiKeyHasher;
import com.ticketing.shared.domain.AuditActor;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.shared.domain.AuditIds;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.ticketing.checkin.domain.exception.OfflineSyncException.*;

/**
 * Sync v2 (D-B08-04) and the lease heartbeat (D-B08-35). Not transactional as a whole: like the online engine every item commits on its own and is
 * acknowledged only after that commit. Rule S0: only a PROVISIONAL_ADMIT is handed to the Admission Engine (which re-decides everything with the
 * server clock); every other observation is stored as a client claim and never becomes an admission. Authentication precedes every lookup.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OfflineSyncService {

    public static final String RECORDED = "RECORDED";
    public static final String ST_ACKED = "ACKED";
    public static final String ST_RETRY = "RETRY";
    public static final String ST_REJECTED = "REJECTED";

    public record Item(UUID idempotencyKey, long seq, String kind, String localDecision, String localReason, String qrPayload, Instant clientCheckinAt) { }

    public record Command(String deviceKey, UUID batchId, UUID designationId, int authorityEpoch, boolean closing, List<Item> items) { }

    public record ItemResult(UUID idempotencyKey, long seq, String status, String outcome, String error) { }

    public record Authority(String state, int epoch, Instant leaseNotAfter) { }

    public record Result(UUID batchId, Instant serverReceivedAt, List<ItemResult> items, long watermark, List<Long> gaps, Authority authority, boolean closeCandidate) { }

    public record Lease(String state, int epoch, Instant leaseNotAfter, Instant serverTime, boolean leaseGranted, String reason) { }

    private final DeviceRepositoryPort devices;
    private final OfflineAuthorityPort authority;
    private final OfflineSyncPort store;
    private final SubmitCheckinUseCase engine;
    private final CheckinRecordRepositoryPort records;
    private final ApiKeyHasher apiKeyHasher;
    private final Clock clock;
    private final OfflineAudit audit;
    private final PlatformTransactionManager txManager;

    @Value("${ticketing.checkin.offline.lease-seconds:900}")
    private long leaseSeconds = 900;

    public Result sync(Command c) {
        Instant now = clock.instant();
        if (c.items() == null || c.items().isEmpty() || c.items().size() > 500 || c.batchId() == null || c.designationId() == null || c.authorityEpoch() < 1) {
            throw new OfflineSyncException(BAD_REQUEST, "A batch needs 1..500 items, a batch id, a designation id and an epoch >= 1");
        }
        CheckinDevice device;
        Designation d;
        try {
            device = authenticate(c.deviceKey(), now);
            d = designationFor(device, c.designationId(), c.authorityEpoch(), true);
        } catch (OfflineSyncException refused) {
            deniedBatch(refused, c);
            throw refused;
        }

        String digest = digest(c.items());
        TransactionTemplate tx = new TransactionTemplate(txManager);
        // AE-OFF-008: the batch identity and its audit fact commit together (a repeat of the same batch is a silent no-op by deterministic id).
        String stored = tx.execute(st -> {
            String s0 = store.registerBatch(c.batchId(), d.designationId(), device.getDeviceId(), digest, c.items().size(), c.closing(), now);
            audit.recordOnce(AuditIds.transition("SYNC_BATCH", c.batchId(), "RECEIVED"),
                    AuditFact.success("SYNC_BATCH_RECEIVED", AuditActor.device(device.getDeviceId()), "SYNC_BATCH", c.batchId()).scope(d.eventId())
                            .after("item_count", c.items().size()).metadata("designation_id", d.designationId(), "authority_epoch", d.epoch(), "closing", c.closing()).build());
            return s0;
        });
        if (!stored.equals(digest)) {
            OfflineSyncException conflict = new OfflineSyncException(BATCH_CONFLICT, "The batch id was already used with different content", device.getDeviceId());
            deniedBatch(conflict, c);
            throw conflict;
        }

        List<ItemResult> results = new ArrayList<>(c.items().size());
        for (Item item : c.items()) {
            results.add(processItem(c, device, d, item, now));
        }

        List<Long> seqs = store.seqs(d.designationId());
        long watermark = 0;
        for (long s : seqs) {
            if (s == watermark + 1) watermark = s; else break;
        }
        List<Long> gaps = new ArrayList<>();
        long expected = watermark + 1;
        for (long s : seqs) {
            while (expected < s && gaps.size() < 500) gaps.add(expected++);
            expected = Math.max(expected, s + 1);
        }
        boolean allAcked = results.stream().allMatch(r -> ST_ACKED.equals(r.status()));
        Designation latest = authority.find(d.designationId()).orElse(d);
        store.touch(d.designationId(), now, null); // contact only: a synchronisation can NEVER extend a lease or change the authority state
        boolean closeCandidate = c.closing() && allAcked && gaps.isEmpty() && latest.state() != OfflineAuthorityState.ACTIVE
                && results.stream().noneMatch(r -> "NOT_AUTHORIZED".equals(r.outcome()));
        if (closeCandidate) store.markCloseCandidate(c.batchId());
        if (allAcked) { // AE-OFF-009, once per batch (deterministic id)
            tx.executeWithoutResult(st -> audit.recordOnce(AuditIds.transition("SYNC_BATCH", c.batchId(), "ACKNOWLEDGED"),
                    AuditFact.success("SYNC_BATCH_ACKNOWLEDGED", AuditActor.device(device.getDeviceId()), "SYNC_BATCH", c.batchId()).scope(d.eventId())
                            .after("item_count", results.size(), "acked_count", results.size()).metadata("designation_id", d.designationId(), "authority_epoch", d.epoch()).build()));
        }
        return new Result(c.batchId(), now, results, watermark, gaps,
                new Authority(latest.state().name(), latest.epoch(), store.leaseNotAfter(d.designationId()).orElse(null)), closeCandidate);
    }

    /** Which authority (if any) this device currently holds; the device then asks for the bundle and lease with that id and epoch. */
    public Optional<OfflineSyncPort.OpenAuthority> currentAuthority(String deviceKey) {
        return store.openAuthorityOfDevice(authenticate(deviceKey, clock.instant()).getDeviceId());
    }

    /** Heartbeat: extends the lease of an ACTIVE authority only; every other state is reported so the device terminates its authority. */
    public Lease lease(String deviceKey, UUID designationId, int epoch) {
        Instant now = clock.instant();
        CheckinDevice device = authenticate(deviceKey, now);
        Designation d = designationFor(device, designationId, epoch, true);
        String eventStatus = store.eventStatus(d.eventId()).orElse("UNKNOWN");
        if (d.state() != OfflineAuthorityState.ACTIVE) {
            store.touch(designationId, now, null);
            return new Lease(d.state().name(), d.epoch(), null, now, false, "AUTHORITY_" + d.state());
        }
        if (!"PUBLISHED".equals(eventStatus)) {
            store.touch(designationId, now, null);
            return new Lease(d.state().name(), d.epoch(), null, now, false, "EVENT_" + eventStatus);
        }
        Instant until = store.touch(designationId, now, now.plus(Duration.ofSeconds(leaseSeconds))).orElse(now);
        return new Lease(d.state().name(), d.epoch(), until, now, true, null);
    }

    private ItemResult processItem(Command c, CheckinDevice device, Designation d, Item item, Instant batchNow) {
        try {
            if (item.idempotencyKey() == null || item.seq() < 1 || item.qrPayload() == null || item.qrPayload().isBlank() || item.qrPayload().length() > 4096
                    || item.clientCheckinAt() == null || item.localDecision() == null || item.kind() == null
                    || !List.of("ADMISSION", "OBSERVATION").contains(item.kind())
                    || !List.of("PROVISIONAL_ADMIT", "PROVISIONAL_DENY", "NO_DECISION").contains(item.localDecision())
                    || item.localReason() != null && item.localReason().length() > 40) {
                return new ItemResult(item.idempotencyKey(), item.seq(), ST_REJECTED, null, "INVALID_ITEM");
            }
            boolean admit = "PROVISIONAL_ADMIT".equals(item.localDecision());
            if (admit && "OBSERVATION".equals(item.kind())) {
                return new ItemResult(item.idempotencyKey(), item.seq(), ST_REJECTED, null, "NOT_ELIGIBLE");
            }
            // The authority boundary: nothing the device claims AFTER its authority ended may reach the Admission Engine through this path.
            Instant boundary = boundary(d);
            boolean afterAuthority = boundary != null && item.clientCheckinAt().isAfter(boundary);
            boolean engineBound = admit && "ADMISSION".equals(item.kind()) && !afterAuthority;
            String fingerprint = fingerprint(device.getDeviceId(), item);

            Optional<Observation> prior = store.findByKey(item.idempotencyKey());
            if (prior.isPresent()) {
                return replay(prior.get(), device, item, fingerprint);
            }
            Optional<Observation> sameSeq = store.findBySeq(d.designationId(), item.seq());
            if (sameSeq.isPresent()) { // a different key already owns this sequence number
                auditItemConflict(c, device, d, item, "OFFLINE_SEQ_CONFLICT");
                return new ItemResult(item.idempotencyKey(), item.seq(), ST_REJECTED, null, "OFFLINE_SEQ_CONFLICT");
            }

            String outcome = afterAuthority && admit && "ADMISSION".equals(item.kind()) ? "NOT_AUTHORIZED" : RECORDED;
            Long recordId = null;
            UUID ticketId = null;
            if (engineBound) {
                CheckinRecord record = engine.submitCheckin(new SubmitCheckinCommand(c.deviceKey(), item.qrPayload(), item.idempotencyKey(), item.clientCheckinAt()));
                if (record.getOutcome() == CheckinOutcome.DEVICE_REVOKED || record.getOutcome() == CheckinOutcome.DEVICE_NOT_FOUND) {
                    return new ItemResult(item.idempotencyKey(), item.seq(), ST_RETRY, null, "DEVICE_REVOKED_DURING_BATCH"); // unacked: the client keeps it
                }
                outcome = record.getOutcome().name();
                // The engine returns the attempt it built; the committed row (and its id) is read back by the authenticated identity and linked
                // ONLY if it provably is this device's record for this authority's event (never an unrelated admission that shares a key).
                Optional<CheckinRecord> committed = records.findAuthenticatedByIdempotencyKey(item.idempotencyKey());
                if (committed.isPresent() && (!device.getDeviceId().equals(committed.get().getDeviceId())
                        || committed.get().getEventId() != null && !d.eventId().equals(committed.get().getEventId()))) {
                    return new ItemResult(item.idempotencyKey(), item.seq(), ST_REJECTED, null, "CHECKIN_REQUEST_CONFLICT");
                }
                recordId = committed.map(CheckinRecord::getId).orElse(null);
                ticketId = record.getTicketId();
            }
            NewObservation row = new NewObservation(item.idempotencyKey(), d.designationId(), device.getDeviceId(), d.eventId(), d.epoch(), item.seq(),
                    item.kind(), item.localDecision(), item.localReason(), fingerprint, ticketId, item.clientCheckinAt(), batchNow, c.batchId(), outcome, recordId,
                    afterAuthority ? "AFTER_AUTHORITY" : "NONE", null);
            final String finalOutcome = outcome;
            final Long finalRecordId = recordId;
            // AE-OFF-007 (OBSERVED, actor = the device): the CLIENT's claim. It commits with the observation row; the engine's own AE-ADM-* fact is the
            // authoritative one and is linked through record_id/authoritative_outcome. An observation is never an authorization source.
            Boolean inserted = new TransactionTemplate(txManager).execute(st -> {
                boolean ok = store.insert(row);
                if (ok) {
                    audit.recordOnce(AuditIds.transition("OFFLINE_OBSERVATION", item.idempotencyKey(), "OBSERVED"),
                            AuditFact.of("LOCAL_PROVISIONAL_ADMISSION_OBSERVED", "OBSERVED", AuditActor.device(device.getDeviceId()), "OFFLINE_OBSERVATION", item.idempotencyKey())
                                    .scope(d.eventId()).after("local_decision", item.localDecision())
                                    .metadata("offline_seq", item.seq(), "designation_id", d.designationId(), "authority_epoch", d.epoch(), "source", "OFFLINE_SYNC",
                                            "client_reported_at", item.clientCheckinAt().toString(), "server_received_at", batchNow.toString(), "local_reason", item.localReason(),
                                            "ticket_id", row.ticketId(), "authoritative_outcome", finalOutcome, "record_id", finalRecordId,
                                            "reconciliation_status", row.reconciliationStatus()).build());
                }
                return ok;
            });
            if (!Boolean.TRUE.equals(inserted)) { // concurrent identical request or a different owner of the key/sequence
                return store.findByKey(item.idempotencyKey()).map(p -> replay(p, device, item, fingerprint))
                        .orElseGet(() -> new ItemResult(item.idempotencyKey(), item.seq(), ST_REJECTED, null, "OFFLINE_SEQ_CONFLICT"));
            }
            return new ItemResult(item.idempotencyKey(), item.seq(), ST_ACKED, outcome, null);
        } catch (CheckinRequestConflictException e) {
            auditItemConflict(c, device, d, item, "CHECKIN_REQUEST_CONFLICT");
            return new ItemResult(item.idempotencyKey(), item.seq(), ST_REJECTED, null, "CHECKIN_REQUEST_CONFLICT");
        } catch (DataAccessException e) {
            log.warn("Offline item {} failed temporarily: {}", item.idempotencyKey(), e.getClass().getSimpleName());
            return new ItemResult(item.idempotencyKey(), item.seq(), ST_RETRY, null, "TEMPORARY_FAILURE");
        }
    }

    /** AE-OFF-010 for a refused identity reuse. Durable (own transaction, after any business transaction); never changes the answer. */
    private void auditItemConflict(Command c, CheckinDevice device, Designation d, Item item, String reason) {
        try {
            audit.recordOnceDurably(AuditIds.transition("SYNC_CONFLICT", item.idempotencyKey() + ":" + device.getDeviceId() + ":" + item.seq(), reason),
                    AuditFact.of("SYNC_CONFLICT_DETECTED", "DENIED", AuditActor.device(device.getDeviceId()), "SYNC_BATCH", c.batchId()).scope(d.eventId()).reason(reason)
                            .metadata("batch_id", c.batchId(), "designation_id", d.designationId(), "authority_epoch", d.epoch(), "offline_seq", item.seq()).build());
        } catch (RuntimeException e) {
            log.error("Could not record the sync conflict audit event: {}", e.getClass().getSimpleName());
        }
    }

    /** AE-OFF-010 for a refused batch. Only when the device is known (an unknown key has no actor to attribute). Durable and never changes the refusal. */
    private void deniedBatch(OfflineSyncException refused, Command c) {
        if (refused.getDeviceId() == null) return;
        try {
            audit.recordOnceDurably(AuditIds.transition("SYNC_BATCH", c.batchId() + ":" + refused.getCode(), "REFUSED"),
                    AuditFact.of("SYNC_CONFLICT_DETECTED", "DENIED", AuditActor.device(refused.getDeviceId()), "SYNC_BATCH", c.batchId()).reason(refused.getCode())
                            .metadata("batch_id", c.batchId(), "designation_id", c.designationId(), "authority_epoch", c.authorityEpoch()).build());
        } catch (RuntimeException e) {
            log.error("Could not record the refused-batch audit event: {}", e.getClass().getSimpleName());
        }
    }

    private ItemResult replay(Observation prior, CheckinDevice device, Item item, String fingerprint) {
        if (!device.getDeviceId().equals(prior.deviceId()) || !fingerprint.equals(prior.fingerprint()) || prior.seq() != item.seq()) {
            return new ItemResult(item.idempotencyKey(), item.seq(), ST_REJECTED, null, "CHECKIN_REQUEST_CONFLICT");
        }
        return new ItemResult(item.idempotencyKey(), item.seq(), ST_ACKED, prior.outcome(), null);
    }

    private CheckinDevice authenticate(String deviceKey, Instant now) {
        if (deviceKey == null || deviceKey.isBlank()) {
            throw new OfflineSyncException(DEVICE_NOT_FOUND, "Unknown device");
        }
        CheckinDevice device = devices.findByApiKeyHash(apiKeyHasher.hash(deviceKey))
                .orElseThrow(() -> new OfflineSyncException(DEVICE_NOT_FOUND, "Unknown device"));
        if (device.getStatus() == DeviceStatus.REVOKED) {
            throw new OfflineSyncException(DEVICE_REVOKED, "The device was revoked; keep every unacknowledged observation and reconcile", device.getDeviceId());
        }
        return device;
    }

    /** The designation must belong to this device and carry this epoch. A REVOKED/EXPIRED authority may still synchronise; GRANTED and CLOSED may not. */
    private Designation designationFor(CheckinDevice device, UUID designationId, int epoch, boolean allowTerminating) {
        Designation d = authority.find(designationId).orElseThrow(() -> new OfflineSyncException(AUTHORITY_NOT_ACTIVE, "No such authority for this device", device.getDeviceId()));
        boolean ok = d.deviceId().equals(device.getDeviceId()) && d.epoch() == epoch
                && (d.state() == OfflineAuthorityState.ACTIVE || allowTerminating && (d.state() == OfflineAuthorityState.REVOKED || d.state() == OfflineAuthorityState.EXPIRED));
        if (!ok) {
            throw new OfflineSyncException(AUTHORITY_NOT_ACTIVE, "No such authority for this device", device.getDeviceId());
        }
        return d;
    }

    /** Independent of how the item is later routed, so a retry after the authority changed state still recognises itself. */
    static String fingerprint(UUID deviceId, Item item) {
        return sha256("v2\n" + deviceId + "\n" + item.qrPayload() + "\n" + item.clientCheckinAt().truncatedTo(ChronoUnit.MICROS) + "\n" + item.kind() + "\n" + item.localDecision());
    }

    /**
     * End of the period in which the device was entitled to decide offline: the earlier of the state change to REVOKED/EXPIRED and the lease end.
     * Null while nothing bounds it (an ACTIVE authority that never obtained a lease cannot have been used offline either, but nothing is claimed here).
     */
    private Instant boundary(Designation d) {
        Instant lease = store.leaseNotAfter(d.designationId()).orElse(null);
        Instant ended = d.state() == OfflineAuthorityState.REVOKED || d.state() == OfflineAuthorityState.EXPIRED ? d.stateChangedAt() : null;
        if (lease == null) return ended;
        return ended == null || lease.isBefore(ended) ? lease : ended;
    }

    /**
     * Administrator recovery of the queue of a REVOKED device (it can no longer synchronise). Every item is stored as a claim marked
     * RECOVERED_FOR_REVIEW: NEVER handed to the Admission Engine, never auto-reconciled, never an admission. Closing such an authority needs E2.
     */
    public Result recoverFromRevokedDevice(UUID designationId, List<Item> items, String actor) {
        Instant now = clock.instant();
        if (items == null || items.isEmpty() || items.size() > 500 || actor == null || actor.isBlank()) {
            throw new OfflineSyncException(BAD_REQUEST, "A recovery import needs 1..500 items and an authenticated administrator");
        }
        Designation d = authority.find(designationId).orElseThrow(() -> new OfflineSyncException(AUTHORITY_NOT_ACTIVE, "No such authority"));
        if (!"REVOKED".equals(authority.deviceStatusOf(designationId).orElse(""))) {
            throw new OfflineSyncException(AUTHORITY_NOT_ACTIVE, "Recovery import is only for a revoked device; an active device synchronises itself");
        }
        if (d.state() == OfflineAuthorityState.CLOSED) {
            throw new OfflineSyncException(AUTHORITY_NOT_ACTIVE, "The authority is already closed");
        }
        UUID batchId = UUID.nameUUIDFromBytes(("recovery:" + designationId + ":" + digest(items)).getBytes(StandardCharsets.UTF_8)); // same file = same batch (replay safe)
        String stored = store.registerBatch(batchId, designationId, d.deviceId(), digest(items), items.size(), false, now);
        if (!stored.equals(digest(items))) throw new OfflineSyncException(BATCH_CONFLICT, "The recovery batch id was already used with different content");
        List<ItemResult> results = new ArrayList<>();
        for (Item item : items) {
            try {
                String fp = fingerprint(d.deviceId(), item);
                Optional<Observation> prior = store.findByKey(item.idempotencyKey());
                if (prior.isPresent()) {
                    boolean same = prior.get().deviceId().equals(d.deviceId()) && prior.get().fingerprint().equals(fp) && prior.get().seq() == item.seq();
                    results.add(new ItemResult(item.idempotencyKey(), item.seq(), same ? ST_ACKED : ST_REJECTED, same ? prior.get().outcome() : null, same ? null : "CHECKIN_REQUEST_CONFLICT"));
                } else if (store.findBySeq(designationId, item.seq()).isPresent()) {
                    results.add(new ItemResult(item.idempotencyKey(), item.seq(), ST_REJECTED, null, "OFFLINE_SEQ_CONFLICT"));
                } else if (item.idempotencyKey() == null || item.seq() < 1 || item.qrPayload() == null || item.clientCheckinAt() == null || item.kind() == null || item.localDecision() == null) {
                    results.add(new ItemResult(item.idempotencyKey(), item.seq(), ST_REJECTED, null, "INVALID_ITEM"));
                } else {
                    store.insert(new NewObservation(item.idempotencyKey(), designationId, d.deviceId(), d.eventId(), d.epoch(), item.seq(), item.kind(), item.localDecision(),
                            item.localReason(), fp, null, item.clientCheckinAt(), now, batchId, RECORDED, null, "RECOVERED_FOR_REVIEW", actor));
                    results.add(new ItemResult(item.idempotencyKey(), item.seq(), ST_ACKED, RECORDED, null));
                }
            } catch (DataAccessException e) {
                results.add(new ItemResult(item.idempotencyKey(), item.seq(), ST_RETRY, null, "TEMPORARY_FAILURE"));
            }
        }
        // AE-OFF-012: emitted only when EVERY recovered item is stored (no RETRY), never for a rejected request (the catalog defines SUCCESS only).
        // The id is deterministic per designation + batch, so a replay of the same import records nothing new; if the ledger write fails the call fails and
        // the administrator repeats the same import (replay safe).
        if (results.stream().noneMatch(r -> ST_RETRY.equals(r.status()))) {
            new TransactionTemplate(txManager).executeWithoutResult(st -> audit.recordOnce(AuditIds.transition("OFFLINE_DESIGNATION", designationId, "RECOVERED:" + batchId),
                    AuditFact.success("OFFLINE_OBSERVATIONS_RECOVERED", audit.currentActor(), "OFFLINE_DESIGNATION", designationId).scope(d.eventId())
                            .after("item_count", results.stream().filter(r -> ST_ACKED.equals(r.status())).count()).metadata("device_id", d.deviceId(), "batch_id", batchId).build()));
        }
        return new Result(batchId, now, results, 0, List.of(), new Authority(d.state().name(), d.epoch(), null), false);
    }

    public List<OfflineSyncPort.ReviewRow> reviewRows(UUID designationId) {
        return store.reviewRows(designationId);
    }

    static String digest(List<Item> items) {
        StringBuilder sb = new StringBuilder();
        for (Item i : items) sb.append(i.idempotencyKey()).append(':').append(i.seq()).append(':').append(i.localDecision()).append('\n');
        return sha256(sb.toString());
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
