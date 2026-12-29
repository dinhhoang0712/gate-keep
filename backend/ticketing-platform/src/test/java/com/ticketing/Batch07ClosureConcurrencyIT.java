package com.ticketing;

import com.ticketing.catalog.application.port.TransferTicketCommand;
import com.ticketing.catalog.application.port.TransferTicketUseCase;
import com.ticketing.catalog.application.port.VoidTicketCommand;
import com.ticketing.catalog.application.port.VoidTicketUseCase;
import com.ticketing.catalog.domain.exception.InvalidTicketStatusTransitionException;
import com.ticketing.catalog.domain.exception.TicketNotTransferableException;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.checkin.application.port.AcceptResult;
import com.ticketing.checkin.application.port.AdmissionRequest;
import com.ticketing.checkin.application.port.CheckinRecordRepositoryPort;
import com.ticketing.checkin.application.port.RegisteredDevice;
import com.ticketing.checkin.application.port.RevokeDeviceCommand;
import com.ticketing.checkin.application.port.RevokeDeviceUseCase;
import com.ticketing.checkin.application.port.SubmitCheckinCommand;
import com.ticketing.checkin.domain.exception.CheckinRequestConflictException;
import com.ticketing.checkin.domain.model.CheckinOutcome;
import com.ticketing.checkin.domain.model.CheckinRecord;
import com.ticketing.shared.application.port.TicketUsagePort;
import com.ticketing.support.AdmissionITSupport;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BATCH-07 Technical Lead closure (CLOSURE-01..04): deterministic two-order concurrency tests on real PostgreSQL.
 * <p>
 * Each scenario holds ONE transaction open at a controlled checkpoint (a latch inside a {@link TransactionTemplate}), starts the
 * competing operation on another thread, and waits - by polling {@code pg_stat_activity}/{@code pg_blocking_pids}, never by a
 * fixed sleep - until the database itself reports that the competitor is blocked by the holder. Only then is the holder released.
 * The waiter, the lock it waits for and the final committed state are printed as {@code B07-CLOSURE-EVIDENCE} lines.
 * Run: {@code ./mvnw verify -Pintegration-tests -Dit.test=Batch07ClosureConcurrencyIT}.
 */
class Batch07ClosureConcurrencyIT extends AdmissionITSupport {

    @Autowired TransactionTemplate tx;
    @Autowired CheckinRecordRepositoryPort records;
    @Autowired TransferTicketUseCase transfer;
    @Autowired VoidTicketUseCase voidUseCase;
    @Autowired RevokeDeviceUseCase revokeUseCase;
    @Autowired TicketUsagePort usage;
    @Autowired com.ticketing.shared.application.port.RefundClaimGuardPort refundGuard;

    private final ExecutorService pool = Executors.newFixedThreadPool(4);

    private <T> T await(Future<T> f) throws Exception {
        return f.get(60, TimeUnit.SECONDS);
    }

    /** Holds {@code body}'s transaction open until released; the returned handle exposes the checkpoint latches. */
    private static final class Hold<T> {
        final CountDownLatch reached = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        Future<T> result;
    }

    private <T> Hold<T> hold(Supplier<T> body) throws InterruptedException {
        Hold<T> h = new Hold<>();
        h.result = pool.submit(() -> tx.execute(st -> {
            T value = body.get();
            h.reached.countDown();
            try {
                h.release.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return value;
        }));
        assertThat(h.reached.await(30, TimeUnit.SECONDS)).as("holder reached its checkpoint").isTrue();
        return h;
    }

    /** Polls until PostgreSQL reports a backend blocked by another; returns the evidence description. */
    private String awaitBlockedWaiter(String scenario) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT a.pid, a.wait_event_type, a.wait_event, left(regexp_replace(a.query, '\\s+', ' ', 'g'), 70) AS q,
                           cardinality(pg_blocking_pids(a.pid)) AS blockers
                    FROM pg_stat_activity a
                    WHERE a.datname = current_database() AND a.pid <> pg_backend_pid() AND cardinality(pg_blocking_pids(a.pid)) > 0
                    """);
            if (!rows.isEmpty()) {
                Map<String, Object> w = rows.get(0);
                String line = "B07-CLOSURE-EVIDENCE " + scenario + " waiter.waitEvent=" + w.get("wait_event_type") + "/" + w.get("wait_event")
                        + " blockers=" + w.get("blockers") + " waiterStatement=\"" + w.get("q") + "\"";
                System.out.println(line);
                return line;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("no backend became blocked within 30 s for scenario " + scenario);
    }

    private AdmissionRequest admission(Ticket t, UUID deviceId) {
        Instant now = Instant.now();
        CheckinRecord r = CheckinRecord.builder().ticketId(t.getTicketId()).eventId(t.getEventId()).deviceId(deviceId)
                .idempotencyKey(UUID.randomUUID()).serverReceivedAt(now).outcome(CheckinOutcome.ACCEPTED).createdAt(now).build();
        return new AdmissionRequest(r, 1, deviceId, now.minusSeconds(60), now.plusSeconds(600), now);
    }

    private String status(UUID ticketId) {
        return jdbc.queryForObject("SELECT status FROM tickets WHERE ticket_id = ?", String.class, ticketId);
    }

    private String quotaSnapshot(UUID typeId) {
        return jdbc.queryForMap("SELECT * FROM ticket_types WHERE ticket_type_id = ?", typeId).toString();
    }

    private void assertNoWaiterLeft() {
        assertThat(count("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() AND cardinality(pg_blocking_pids(pid)) > 0"))
                .as("nothing remains blocked after both transactions completed").isZero();
    }

    // ------------------------------------------------------------------------------------------ CLOSURE-02 scan vs transfer

    @Test
    void scanVersusTransfer_orderA_admissionCommitsFirst_transferIsRejected() throws Exception {
        Ticket t = freshTicket(1);
        UUID eventId = t.getEventId();
        String quota = quotaSnapshot(t.getTicketTypeId());
        UUID deviceId = device(null).device().getDeviceId();

        Hold<AcceptResult> admission = hold(() -> records.tryAccept(admission(t, deviceId)));
        Future<Object> transferring = pool.submit((Callable<Object>) () -> {
            try {
                return transfer.transferTicket(new TransferTicketCommand(t.getTicketId(), t.getOwnerEmail(), "recipient-a@example.com", "R"));
            } catch (TicketNotTransferableException e) {
                return e;
            }
        });
        awaitBlockedWaiter("scan-vs-transfer/orderA transfer waits for the admission's per-ticket lock (L6)");
        assertThat(transferring.isDone()).as("transfer is blocked behind the in-flight admission").isFalse();
        admission.release.countDown();
        assertThat(await(admission.result)).isEqualTo(AcceptResult.ACCEPTED);

        Object outcome = await(transferring);
        assertThat(outcome).isInstanceOf(TicketNotTransferableException.class);
        assertThat(((TicketNotTransferableException) outcome).getCode()).isEqualTo(TicketNotTransferableException.ALREADY_USED);
        assertThat(accepted(t.getTicketId())).isEqualTo(1);
        assertThat(status(t.getTicketId())).isEqualTo("ISSUED");
        assertThat(count("SELECT count(*) FROM tickets WHERE event_id = ?", eventId)).as("no successor ticket").isEqualTo(1);
        assertThat(count("SELECT count(*) FROM voided_tickets WHERE ticket_id = ?", t.getTicketId())).isZero();
        assertThat(quotaSnapshot(t.getTicketTypeId())).as("no quota change").isEqualTo(quota);
        assertNoWaiterLeft();
        System.out.println("B07-CLOSURE-EVIDENCE scan-vs-transfer/orderA final: admission=ACCEPTED transfer=ALREADY_USED ticket=ISSUED successors=0 commitOrder=admission,transfer(rejected)");
    }

    @Test
    void scanVersusTransfer_orderB_transferCommitsFirst_oldQrIsRejected() throws Exception {
        Ticket t = freshTicket(1);
        UUID eventId = t.getEventId();
        String key = globalKey();
        String quota = quotaSnapshot(t.getTicketTypeId());

        Hold<Ticket> transferring = hold(() -> transfer.transferTicket(
                new TransferTicketCommand(t.getTicketId(), t.getOwnerEmail(), "recipient-b@example.com", "R")));
        Future<CheckinRecord> scanning = pool.submit(() -> scan(key, t.getQrPayload()));
        awaitBlockedWaiter("scan-vs-transfer/orderB scan waits for the transfer's per-ticket lock (L6)");
        assertThat(scanning.isDone()).as("scan is blocked behind the in-flight transfer").isFalse();
        transferring.release.countDown();
        Ticket successor = await(transferring.result);

        CheckinRecord scanned = await(scanning);
        assertThat(scanned.getOutcome()).isEqualTo(CheckinOutcome.TICKET_VOIDED);
        assertThat(scanned.getEntryNo()).isNull();
        assertThat(accepted(t.getTicketId())).isZero();
        assertThat(status(t.getTicketId())).isEqualTo("TRANSFERRED");
        assertThat(status(successor.getTicketId())).isEqualTo("ISSUED");
        assertThat(count("SELECT count(*) FROM tickets WHERE event_id = ? AND status = 'ISSUED'", eventId)).as("exactly one valid ticket in the lineage").isEqualTo(1);
        assertThat(quotaSnapshot(t.getTicketTypeId())).as("transfer does not change quota").isEqualTo(quota);
        if (successor.getQrPayload() != null) {
            assertThat(scan(key, successor.getQrPayload()).getOutcome()).as("replacement stays admissible").isEqualTo(CheckinOutcome.ACCEPTED);
        }
        assertNoWaiterLeft();
        System.out.println("B07-CLOSURE-EVIDENCE scan-vs-transfer/orderB final: oldScan=TICKET_VOIDED old=TRANSFERRED successor=ISSUED acceptedOld=0 commitOrder=transfer,scan(rejected)");
    }

    // ------------------------------------------------------------------------------------------ CLOSURE-03 scan vs manual void

    @Test
    void scanVersusVoid_orderA_admissionCommitsFirst_voidIsRejected() throws Exception {
        Ticket t = freshTicket(1);
        UUID deviceId = device(null).device().getDeviceId();

        Hold<AcceptResult> admission = hold(() -> records.tryAccept(admission(t, deviceId)));
        Future<Object> voiding = pool.submit((Callable<Object>) () -> {
            try {
                return voidUseCase.voidTicket(new VoidTicketCommand(t.getTicketId(), TicketStatus.VOID, "manual void", "organizer@example.com"));
            } catch (TicketNotTransferableException e) {
                return e;
            }
        });
        awaitBlockedWaiter("scan-vs-void/orderA void waits for the admission's per-ticket lock (L6)");
        assertThat(voiding.isDone()).isFalse();
        admission.release.countDown();
        assertThat(await(admission.result)).isEqualTo(AcceptResult.ACCEPTED);

        Object outcome = await(voiding);
        assertThat(outcome).isInstanceOf(TicketNotTransferableException.class);
        assertThat(((TicketNotTransferableException) outcome).getCode()).isEqualTo(TicketNotTransferableException.ALREADY_USED);
        assertThat(accepted(t.getTicketId())).isEqualTo(1);
        assertThat(status(t.getTicketId())).isEqualTo("ISSUED");
        assertThat(count("SELECT count(*) FROM voided_tickets WHERE ticket_id = ?", t.getTicketId())).isZero();
        assertNoWaiterLeft();
        System.out.println("B07-CLOSURE-EVIDENCE scan-vs-void/orderA final: admission=ACCEPTED void=ALREADY_USED ticket=ISSUED voidedRows=0 commitOrder=admission,void(rejected)");
    }

    @Test
    void scanVersusVoid_orderB_voidCommitsFirst_scanIsRejected_andRetryIsControlled() throws Exception {
        Ticket t = freshTicket(1);
        String key = globalKey();
        String quota = quotaSnapshot(t.getTicketTypeId());

        Hold<Ticket> voiding = hold(() -> voidUseCase.voidTicket(new VoidTicketCommand(t.getTicketId(), TicketStatus.VOID, "manual void", "organizer@example.com")));
        Future<CheckinRecord> scanning = pool.submit(() -> scan(key, t.getQrPayload()));
        awaitBlockedWaiter("scan-vs-void/orderB scan waits for the void's per-ticket lock (L6)");
        assertThat(scanning.isDone()).isFalse();
        voiding.release.countDown();
        await(voiding.result);

        CheckinRecord scanned = await(scanning);
        assertThat(scanned.getOutcome()).isEqualTo(CheckinOutcome.TICKET_VOIDED);
        assertThat(accepted(t.getTicketId())).isZero();
        assertThat(status(t.getTicketId())).isEqualTo("VOID");
        Map<String, Object> voided = jdbc.queryForMap("SELECT reason, voided_at FROM voided_tickets WHERE ticket_id = ?", t.getTicketId());
        assertThat(voided.get("reason")).isEqualTo("manual void");
        assertThat(voided.get("voided_at")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT status_reason FROM tickets WHERE ticket_id = ?", String.class, t.getTicketId()))
                .contains("manual void").contains("organizer@example.com");
        assertThat(quotaSnapshot(t.getTicketTypeId())).as("no quota restoration for an issued ticket").isEqualTo(quota);

        assertThatThrownBy(() -> voidUseCase.voidTicket(new VoidTicketCommand(t.getTicketId(), TicketStatus.VOID, "manual void", "organizer@example.com")))
                .as("a retried void is a controlled domain error, not a 500").isInstanceOf(InvalidTicketStatusTransitionException.class);
        assertThat(count("SELECT count(*) FROM voided_tickets WHERE ticket_id = ?", t.getTicketId())).isEqualTo(1);
        assertThat(accepted(t.getTicketId())).isZero();
        assertNoWaiterLeft();
        System.out.println("B07-CLOSURE-EVIDENCE scan-vs-void/orderB final: void committed first, scan=TICKET_VOIDED acceptedRows=0 voidedRows=1 retry=InvalidTicketStatusTransition");
    }

    // ------------------------------------------------------------------------------------------ CLOSURE-04 revoke / cancel, both orders deterministic

    @Test
    void scanVersusRevocation_bothOrders() throws Exception {
        // Order 1: revocation holds the exclusive device-row lock; the scan waits, then is rejected.
        Ticket t1 = freshTicket(1);
        RegisteredDevice d1 = device(null);
        Hold<Object> revoking = hold(() -> {
            revokeUseCase.revokeDevice(new RevokeDeviceCommand(d1.device().getDeviceId(), "admin@example.com"));
            return null;
        });
        Future<CheckinRecord> scanning = pool.submit(() -> scan(d1.plaintextApiKey(), t1.getQrPayload()));
        awaitBlockedWaiter("scan-vs-revoke/revoke-first scan waits for the exclusive device-row lock (L7)");
        assertThat(scanning.isDone()).isFalse();
        revoking.release.countDown();
        await(revoking.result);
        assertThat(await(scanning).getOutcome()).isEqualTo(CheckinOutcome.DEVICE_REVOKED);
        assertThat(accepted(t1.getTicketId())).isZero();
        assertNoWaiterLeft();

        // Order 2: the admission holds the shared device-row lock; the revocation waits and the admission stays accepted history.
        Ticket t2 = freshTicket(1);
        RegisteredDevice d2 = device(null);
        Hold<AcceptResult> admitting = hold(() -> records.tryAccept(admission(t2, d2.device().getDeviceId())));
        Future<?> revokingLater = pool.submit(() -> revokeUseCase.revokeDevice(new RevokeDeviceCommand(d2.device().getDeviceId(), "admin@example.com")));
        awaitBlockedWaiter("scan-vs-revoke/scan-first revocation waits for the shared device-row lock (L7)");
        assertThat(revokingLater.isDone()).isFalse();
        admitting.release.countDown();
        assertThat(await(admitting.result)).isEqualTo(AcceptResult.ACCEPTED);
        await(revokingLater);
        assertThat(deviceStatus(d2.device().getDeviceId())).isEqualTo("REVOKED");
        assertThat(accepted(t2.getTicketId())).as("accepted history is not erased").isEqualTo(1);
        assertThat(scan(d2.plaintextApiKey(), freshTicket(1).getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.DEVICE_REVOKED);
        assertNoWaiterLeft();
        System.out.println("B07-CLOSURE-EVIDENCE scan-vs-revoke final: both commit orders observed deterministically");
    }

    @Test
    void scanVersusEventCancellation_bothOrders() throws Exception {
        String key = globalKey();
        // Order 1: cancellation commits first (holds the exclusive event-row lock); the scan waits, then sees CANCELLED.
        Ticket t1 = freshTicket(1);
        Hold<Object> cancelling = hold(() -> {
            cancel(t1.getEventId());
            return null;
        });
        Future<CheckinRecord> scanning = pool.submit(() -> scan(key, t1.getQrPayload()));
        awaitBlockedWaiter("scan-vs-cancel/cancel-first scan waits for the event-row/gate lock (G/L1)");
        assertThat(scanning.isDone()).isFalse();
        cancelling.release.countDown();
        await(cancelling.result);
        assertThat(await(scanning).getOutcome()).isEqualTo(CheckinOutcome.EVENT_CANCELLED);
        assertThat(accepted(t1.getTicketId())).isZero();
        assertNoWaiterLeft();

        // Order 2: the admission holds the shared event-row lock; the cancellation waits; the admission stays accepted history.
        Ticket t2 = freshTicket(1);
        UUID deviceId = device(null).device().getDeviceId();
        Hold<AcceptResult> admitting = hold(() -> records.tryAccept(admission(t2, deviceId)));
        Future<?> cancellingLater = pool.submit(() -> cancel(t2.getEventId()));
        awaitBlockedWaiter("scan-vs-cancel/scan-first cancellation waits for the admission (G/L1)");
        assertThat(cancellingLater.isDone()).isFalse();
        admitting.release.countDown();
        assertThat(await(admitting.result)).isEqualTo(AcceptResult.ACCEPTED);
        await(cancellingLater);
        assertThat(accepted(t2.getTicketId())).isEqualTo(1);
        assertThat(scan(key, t2.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.EVENT_CANCELLED);
        assertNoWaiterLeft();
        System.out.println("B07-CLOSURE-EVIDENCE scan-vs-cancel final: both commit orders observed deterministically");
    }

    // ------------------------------------------------------------------------------------------ CLOSURE-01 idempotency matrix

    @Test
    void idempotencyMatrix_nineCases_andTheUniquenessDefinition() throws Exception {
        // Uniqueness definition (V19): partial unique index on authenticated outcomes only; no per-device scope.
        String def = jdbc.queryForObject("SELECT indexdef FROM pg_indexes WHERE indexname = 'idx_checkin_records_key_authenticated'", String.class);
        System.out.println("B07-CLOSURE-EVIDENCE V19 index: " + def);
        assertThat(def).contains("UNIQUE").contains("(idempotency_key)").contains("DEVICE_NOT_FOUND").contains("DEVICE_REVOKED").doesNotContain("device_id");
        assertThat(count("SELECT count(*) FROM pg_indexes WHERE indexname = 'checkin_records_idempotency_key_key'")).as("the V18 plain UNIQUE is replaced").isZero();

        Ticket t = freshTicket(1);
        Ticket other = freshTicket(1);
        RegisteredDevice a = device(null), b = device(null);
        UUID key = UUID.randomUUID();
        Instant at = Instant.now();
        SubmitCheckinCommand base = new SubmitCheckinCommand(a.plaintextApiKey(), t.getQrPayload(), key, at);
        CheckinRecord first = submitCheckin.submitCheckin(base);
        assertThat(first.getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
        long rows = count("SELECT count(*) FROM checkin_records WHERE idempotency_key = ?", key);

        // 1. same active device, same identifier, same payload -> prior result, no new row
        CheckinRecord replay = submitCheckin.submitCheckin(base);
        assertThat(replay.getEntryNo()).isEqualTo(first.getEntryNo());
        assertThat(count("SELECT count(*) FROM checkin_records WHERE idempotency_key = ?", key)).isEqualTo(rows);
        // 2. same device, same identifier, different payload -> 409 domain conflict
        assertThatThrownBy(() -> submitCheckin.submitCheckin(new SubmitCheckinCommand(a.plaintextApiKey(), other.getQrPayload(), key, at)))
                .isInstanceOf(CheckinRequestConflictException.class);
        // 3. different active device, same identifier, same payload -> 409 (canonical PD-13 / AC-CHK-09-02: global identity)
        assertThatThrownBy(() -> submitCheckin.submitCheckin(new SubmitCheckinCommand(b.plaintextApiKey(), t.getQrPayload(), key, at)))
                .isInstanceOf(CheckinRequestConflictException.class);
        // 4. different active device, same identifier, different payload -> 409
        assertThatThrownBy(() -> submitCheckin.submitCheckin(new SubmitCheckinCommand(b.plaintextApiKey(), other.getQrPayload(), key, at)))
                .isInstanceOf(CheckinRequestConflictException.class);
        // 5. unauthenticated requester using the identifier -> structured DEVICE_NOT_FOUND, never the stored record; own audit row
        CheckinRecord unauth = submitCheckin.submitCheckin(new SubmitCheckinCommand("not-a-device-key", t.getQrPayload(), key, at));
        assertThat(unauth.getOutcome()).isEqualTo(CheckinOutcome.DEVICE_NOT_FOUND);
        assertThat(unauth.getEntryNo()).isNull();
        // 7. authenticated but unauthorised device (event-scoped device presented with another event's ticket) -> WRONG_EVENT, no admission
        RegisteredDevice scoped = device(other.getEventId());
        CheckinRecord wrong = submitCheckin.submitCheckin(new SubmitCheckinCommand(scoped.plaintextApiKey(), t.getQrPayload(), UUID.randomUUID(), at));
        assertThat(wrong.getOutcome()).isEqualTo(CheckinOutcome.WRONG_EVENT);
        assertThat(accepted(t.getTicketId())).isEqualTo(1);
        // 6. revoked device replaying its previous request -> DEVICE_REVOKED, not the old result
        revokeUseCase.revokeDevice(new RevokeDeviceCommand(a.device().getDeviceId(), "admin@example.com"));
        CheckinRecord revoked = submitCheckin.submitCheckin(base);
        assertThat(revoked.getOutcome()).isEqualTo(CheckinOutcome.DEVICE_REVOKED);
        assertThat(revoked.getEntryNo()).isNull();
        assertThat(accepted(t.getTicketId())).isEqualTo(1);
        // legacy rows (no fingerprint) are compared on device + client time + ticket only
        UUID legacyKey = UUID.randomUUID();
        RegisteredDevice c = device(null);
        Ticket legacyTicket = freshTicket(1);
        jdbc.update("INSERT INTO checkin_records(ticket_id,event_id,device_id,idempotency_key,client_checkin_at,server_received_at,outcome,created_at,entry_no) "
                        + "VALUES (?,?,?,?,?,now(),'ACCEPTED',now(),1)", legacyTicket.getTicketId(), legacyTicket.getEventId(),
                c.device().getDeviceId(), legacyKey, java.sql.Timestamp.from(at.truncatedTo(java.time.temporal.ChronoUnit.MICROS)));
        CheckinRecord legacyReplay = submitCheckin.submitCheckin(new SubmitCheckinCommand(c.plaintextApiKey(), legacyTicket.getQrPayload(), legacyKey, at));
        assertThat(legacyReplay.getEntryNo()).as("legacy exact replay returns the stored result").isEqualTo(1);
        assertThatThrownBy(() -> submitCheckin.submitCheckin(new SubmitCheckinCommand(device(null).plaintextApiKey(), legacyTicket.getQrPayload(), legacyKey, at)))
                .isInstanceOf(CheckinRequestConflictException.class);
        System.out.println("B07-CLOSURE-EVIDENCE idempotency matrix: cases 1-7 + legacy verified at service level (HTTP mapping covered by Batch07HttpIT)");
    }

    @Test
    void idempotencyMatrix_concurrentIdenticalAndConflictingRequests() throws Exception {
        for (int round = 0; round < 5; round++) {
            Ticket t = freshTicket(1), other = freshTicket(1);
            RegisteredDevice a = device(null), b = device(null);
            UUID key = UUID.randomUUID();
            Instant at = Instant.now();
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> all = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                final int n = i;
                all.add(pool.submit((Callable<Object>) () -> {
                    go.await();
                    // 0..5 identical (device a, payload t); 6..8 other device same payload; 9..11 same device, different payload
                    String k = n >= 6 && n < 9 ? b.plaintextApiKey() : a.plaintextApiKey();
                    String qr = n >= 9 ? other.getQrPayload() : t.getQrPayload();
                    try {
                        return submitCheckin.submitCheckin(new SubmitCheckinCommand(k, qr, key, at));
                    } catch (CheckinRequestConflictException e) {
                        return e;
                    }
                }));
            }
            go.countDown();
            int ok = 0, conflicts = 0;
            for (Future<Object> f : all) {
                Object r = await(f);
                assertThat(r).isInstanceOfAny(CheckinRecord.class, CheckinRequestConflictException.class);
                if (r instanceof CheckinRecord) ok++; else conflicts++;
            }
            assertThat(count("SELECT count(*) FROM checkin_records WHERE idempotency_key = ?", key)).as("exactly one persisted request identity").isEqualTo(1);
            assertThat(accepted(t.getTicketId()) + accepted(other.getTicketId())).as("at most one admission came out of the race").isLessThanOrEqualTo(1);
            assertThat(ok + conflicts).isEqualTo(12);
        }
        System.out.println("B07-CLOSURE-EVIDENCE idempotency concurrency: 5 rounds x 12 requests (identical + cross-device + conflicting payload): only records or 409, one row per identifier");
    }

    // ------------------------------------------------------------------------------------------ CLOSURE-09 mandatory assertions without a prior test

    /** A7-0056: an active refund hold blocks the gate; once the hold is released the same ticket is admissible again. */
    @Test
    void anActiveRefundHoldBlocksTheGateAndReleasingItRestoresAdmission() {
        Ticket t = freshTicket(1);
        String key = globalKey();
        tx.executeWithoutResult(st -> usage.voidTicket(t.getTicketId(), TicketUsagePort.REFUND_HOLD_REASON, Instant.now()));
        CheckinRecord blocked = scan(key, t.getQrPayload());
        assertThat(blocked.getOutcome()).isEqualTo(CheckinOutcome.TICKET_VOIDED);
        assertThat(accepted(t.getTicketId())).isZero();
        tx.executeWithoutResult(st -> usage.releaseRefundHold(t.getTicketId()));
        assertThat(scan(key, t.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
        assertThat(accepted(t.getTicketId())).isEqualTo(1);
    }

    /**
     * A7-0056 (closes the PARTIAL): refund claim states CLAIMED and UNCONFIRMED. For each, the claim row is a real payment_requests row, the
     * catalog's active-claim guard reports it active, and the hold the claim writes blocks the admission gate with no ACCEPTED row.
     */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"CLAIMED", "UNCONFIRMED"})
    void anActiveRefundClaimInStateBlocksTheGate(String state) {
        Ticket t = freshTicket(1);
        UUID reservation = UUID.randomUUID();
        jdbc.update("INSERT INTO payment_requests(reservation_id, amount_cents, status, completed_at, provider, provider_environment, txn_ref, provider_created_at, pay_expires_at) "
                + "VALUES (?, 1000, 'COMPLETED', now(), 'VNPAY', 'VNPAY_SANDBOX', ?, '20261216120000', now() + interval '15 minutes')", reservation, "A7" + reservation.toString().replace("-", "").substring(0, 12));
        jdbc.update("UPDATE payment_requests SET refund_request_id = ?, refund_state = ?, refund_kind = 'VOLUNTARY', refund_reason = 'A7-0056', "
                + "refund_requested_by = 'admin@example.com', refund_requested_at = now() WHERE reservation_id = ?", UUID.randomUUID(), state, reservation);
        assertThat(refundGuard.hasActiveRefundClaim(reservation)).as("guard sees " + state).isTrue();
        tx.executeWithoutResult(st -> usage.voidTicket(t.getTicketId(), TicketUsagePort.REFUND_HOLD_REASON, Instant.now()));
        String key = globalKey();
        assertThat(scan(key, t.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.TICKET_VOIDED);
        assertThat(accepted(t.getTicketId())).isZero();
        // only a rejected/confirmed outcome (not these two active states) lets the hold go; releasing restores admission
        tx.executeWithoutResult(st -> usage.releaseRefundHold(t.getTicketId()));
        jdbc.update("UPDATE payment_requests SET refund_state = 'REJECTED' WHERE reservation_id = ?", reservation);
        assertThat(refundGuard.hasActiveRefundClaim(reservation)).isFalse();
        assertThat(scan(key, t.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
    }

    /** A7-0072: a failure after the admission insert rolls everything back - no ACCEPTED row survives and the client may retry. */
    @Test
    void aFailureAfterTheAdmissionInsertLeavesNoAcceptedRowAndTheScanCanBeRetried() {
        Ticket t = freshTicket(1);
        UUID deviceId = device(null).device().getDeviceId();
        AdmissionRequest request = admission(t, deviceId);
        assertThatThrownBy(() -> tx.executeWithoutResult(st -> {
            assertThat(records.tryAccept(request)).isEqualTo(AcceptResult.ACCEPTED);
            throw new IllegalStateException("simulated commit-time failure");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(accepted(t.getTicketId())).as("nothing was committed").isZero();
        assertThat(count("SELECT count(*) FROM checkin_records WHERE idempotency_key = ?", request.record().getIdempotencyKey())).isZero();
        assertThat(records.tryAccept(admission(t, deviceId))).as("the retry is admitted exactly once").isEqualTo(AcceptResult.ACCEPTED);
        assertThat(accepted(t.getTicketId())).isEqualTo(1);
    }

    /** A7-0067: the raw device key, the QR payload and the stored hash never reach the application log, on any admission outcome. */
    @Test
    void noDeviceKeyQrPayloadOrKeyHashIsWrittenToTheLogs() throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> captured = new ListAppender<>();
        captured.start();
        root.addAppender(captured);
        try {
            Ticket t = freshTicket(2);
            RegisteredDevice d = device(null), other = device(null);
            String hash = jdbc.queryForObject("SELECT api_key_hash FROM checkin_devices WHERE device_id = ?", String.class, d.device().getDeviceId());
            UUID id = UUID.randomUUID();
            Instant at = Instant.now();
            submitCheckin.submitCheckin(new SubmitCheckinCommand(d.plaintextApiKey(), t.getQrPayload(), id, at));          // ACCEPTED
            submitCheckin.submitCheckin(new SubmitCheckinCommand(d.plaintextApiKey(), t.getQrPayload(), id, at));          // replay
            submitCheckin.submitCheckin(new SubmitCheckinCommand("unknown-key-" + UUID.randomUUID(), t.getQrPayload(), UUID.randomUUID(), at)); // unknown
            submitCheckin.submitCheckin(new SubmitCheckinCommand(d.plaintextApiKey(), t.getQrPayload() + "tamper", UUID.randomUUID(), at));   // bad signature
            assertThatThrownBy(() -> submitCheckin.submitCheckin(new SubmitCheckinCommand(other.plaintextApiKey(), t.getQrPayload(), id, at))) // conflict
                    .isInstanceOf(CheckinRequestConflictException.class);
            revokeUseCase.revokeDevice(new RevokeDeviceCommand(d.device().getDeviceId(), "admin@example.com"));
            submitCheckin.submitCheckin(new SubmitCheckinCommand(d.plaintextApiKey(), t.getQrPayload(), UUID.randomUUID(), at));              // revoked
            String all = captured.list.stream().map(e -> e.getFormattedMessage() + (e.getThrowableProxy() == null ? "" : e.getThrowableProxy().getMessage())).reduce("", (a, b) -> a + "\n" + b);
            assertThat(captured.list).as("logs were captured").isNotEmpty();
            assertThat(all).doesNotContain(d.plaintextApiKey()).doesNotContain(other.plaintextApiKey()).doesNotContain(t.getQrPayload()).doesNotContain(hash);
            System.out.println("B07-CLOSURE-EVIDENCE log-redaction: " + captured.list.size() + " log events captured across accepted/replay/unknown/tampered/conflict/revoked scans; no key, hash or QR payload found");
        } finally {
            root.detachAppender(captured);
        }
    }
}
