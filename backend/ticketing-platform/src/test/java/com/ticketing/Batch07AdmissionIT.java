package com.ticketing;

import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.checkin.application.port.AcceptResult;
import com.ticketing.checkin.application.port.AdmissionRequest;
import com.ticketing.checkin.application.port.CheckinRecordRepositoryPort;
import com.ticketing.checkin.application.port.DeviceRepositoryPort;
import com.ticketing.checkin.application.port.ListCheckinRecordsUseCase;
import com.ticketing.checkin.application.port.RegisteredDevice;
import com.ticketing.checkin.application.port.RevokeDeviceCommand;
import com.ticketing.checkin.application.port.RevokeDeviceUseCase;
import com.ticketing.checkin.application.port.SubmitCheckinCommand;
import com.ticketing.checkin.domain.exception.CheckinRequestConflictException;
import com.ticketing.checkin.domain.model.CheckinDevice;
import com.ticketing.checkin.domain.model.CheckinOutcome;
import com.ticketing.checkin.domain.model.CheckinRecord;
import com.ticketing.checkin.domain.model.DeviceStatus;
import com.ticketing.checkin.infrastructure.security.ApiKeyHasher;
import com.ticketing.support.AdmissionITSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BATCH-07 mandatory local assertions against real PostgreSQL (Testcontainers; never the Development database or broker).
 * Run: {@code ./mvnw verify -Pintegration-tests -Dit.test=Batch07AdmissionIT}.
 */
class Batch07AdmissionIT extends AdmissionITSupport {

    @Autowired DeviceRepositoryPort devices;
    @Autowired RevokeDeviceUseCase revokeUseCase;
    @Autowired CheckinRecordRepositoryPort records;
    @Autowired ListCheckinRecordsUseCase history;
    @Autowired TransactionTemplate tx;
    @Autowired ApiKeyHasher hasher;

    private void revoke(UUID deviceId) {
        revokeUseCase.revokeDevice(new RevokeDeviceCommand(deviceId, "admin@example.com"));
    }

    private Instant revokedAt(UUID id) {
        return jdbc.queryForObject("SELECT revoked_at FROM checkin_devices WHERE device_id = ?", Timestamp.class, id).toInstant();
    }

    private AdmissionRequest request(Ticket t, UUID deviceId, Instant from, Instant until, Instant at) {
        CheckinRecord r = CheckinRecord.builder().ticketId(t.getTicketId()).eventId(t.getEventId()).deviceId(deviceId)
                .idempotencyKey(UUID.randomUUID()).serverReceivedAt(at).outcome(CheckinOutcome.ACCEPTED).createdAt(at).build();
        return new AdmissionRequest(r, 1, deviceId, from, until, at);
    }

    private <T> T await(Future<T> f) throws Exception {
        return f.get(60, TimeUnit.SECONDS);
    }

    // ------------------------------------------------------------------------------------------ F7-01 (P0)

    @Test
    void F7_01_theOriginalMechanismResurrectsARevokedDeviceAndTheScanPathNoLongerDoes() {
        RegisteredDevice d = device(null);
        UUID id = d.device().getDeviceId();
        CheckinDevice stale = devices.findByApiKeyHash(hasher.hash(d.plaintextApiKey())).orElseThrow();
        revoke(id);
        assertThat(deviceStatus(id)).isEqualTo("REVOKED");
        stale.setLastSeenAt(Instant.now());
        devices.save(stale);
        assertThat(deviceStatus(id)).as("characterisation: a whole-entity save of a stale copy reactivates (the F7-01 mechanism)")
                .isEqualTo("ACTIVE");

        RegisteredDevice d2 = device(null);
        UUID id2 = d2.device().getDeviceId();
        CheckinDevice stale2 = devices.findByApiKeyHash(hasher.hash(d2.plaintextApiKey())).orElseThrow();
        revoke(id2);
        Instant original = revokedAt(id2);
        devices.touchLastSeen(stale2.getDeviceId(), Instant.now().plusSeconds(60), Duration.ZERO);
        assertThat(deviceStatus(id2)).isEqualTo("REVOKED");
        assertThat(revokedAt(id2)).isEqualTo(original);
        for (int i = 0; i < 5; i++) {
            assertThat(scan(d2.plaintextApiKey(), freshTicket(1).getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.DEVICE_REVOKED);
        }
        assertThat(deviceStatus(id2)).isEqualTo("REVOKED");
        assertThat(count("SELECT count(*) FROM checkin_records WHERE device_id = ? AND outcome = 'ACCEPTED'", id2)).isZero();
    }

    @Test
    void lastSeenIsMonotonicThrottledAndTouchesNothingElse() {
        RegisteredDevice d = device(null);
        UUID id = d.device().getDeviceId();
        var before = jdbc.queryForMap("SELECT status, event_id, api_key_hash, created_by, revoked_at FROM checkin_devices WHERE device_id = ?", id);
        Instant t1 = Instant.parse("2026-12-13T10:00:00Z");
        devices.touchLastSeen(id, t1, Duration.ofSeconds(5));
        devices.touchLastSeen(id, t1.minusSeconds(100), Duration.ofSeconds(5));
        devices.touchLastSeen(id, t1.plusSeconds(2), Duration.ofSeconds(5));
        assertThat(jdbc.queryForObject("SELECT last_seen_at FROM checkin_devices WHERE device_id = ?", Timestamp.class, id).toInstant()).isEqualTo(t1);
        devices.touchLastSeen(id, t1.plusSeconds(10), Duration.ofSeconds(5));
        assertThat(jdbc.queryForObject("SELECT last_seen_at FROM checkin_devices WHERE device_id = ?", Timestamp.class, id).toInstant()).isEqualTo(t1.plusSeconds(10));
        assertThat(jdbc.queryForMap("SELECT status, event_id, api_key_hash, created_by, revoked_at FROM checkin_devices WHERE device_id = ?", id)).isEqualTo(before);
    }

    // ------------------------------------------------------------------------------------------ F7-02 / D-B07-03

    @Test
    void F7_02_revocationCommittedBeforeTheAuthoritativeStepRejects() {
        Ticket t = freshTicket(1);
        RegisteredDevice d = device(null);
        revoke(d.device().getDeviceId());
        Instant now = Instant.now();
        assertThat(records.tryAccept(request(t, d.device().getDeviceId(), now.minusSeconds(60), now.plusSeconds(600), now)))
                .isEqualTo(AcceptResult.DEVICE_REVOKED);
        assertThat(accepted(t.getTicketId())).isZero();
    }

    @Test
    void F7_02_anAdmissionHoldingTheSharedDeviceLockMakesRevocationWaitAndAcceptedHistoryIsKept() throws Exception {
        Ticket t = freshTicket(1);
        RegisteredDevice d = device(null);
        UUID id = d.device().getDeviceId();
        CountDownLatch admitted = new CountDownLatch(1), release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Instant now = Instant.now();
        Future<AcceptResult> admission = pool.submit(() -> tx.execute(st -> {
            AcceptResult r = records.tryAccept(request(t, id, now.minusSeconds(60), now.plusSeconds(600), now));
            admitted.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return r;
        }));
        assertThat(admitted.await(30, TimeUnit.SECONDS)).isTrue();
        Future<?> revocation = pool.submit(() -> revoke(id));
        Thread.sleep(1500);
        assertThat(revocation.isDone()).as("revocation waits for the in-flight admission (exclusive vs shared device-row lock)").isFalse();
        long waiting = count("SELECT count(*) FROM pg_locks WHERE NOT granted");
        System.out.println("B07-EVIDENCE order-B ungranted-locks=" + waiting);
        assertThat(waiting).isGreaterThanOrEqualTo(1);
        release.countDown();
        assertThat(await(admission)).isEqualTo(AcceptResult.ACCEPTED);
        await(revocation);
        pool.shutdownNow();
        assertThat(deviceStatus(id)).isEqualTo("REVOKED");
        assertThat(accepted(t.getTicketId())).as("accepted history is not retroactively erased").isEqualTo(1);
        assertThat(scan(d.plaintextApiKey(), freshTicket(1).getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.DEVICE_REVOKED);
    }

    @Test
    void F7_02_randomisedRevokeVersusScanRounds() throws Exception {
        int acceptedFirst = 0, rejected = 0;
        for (int round = 0; round < 25; round++) {
            Ticket t = freshTicket(1);
            RegisteredDevice d = device(null);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            Future<CheckinRecord> fs = pool.submit(() -> {
                go.await();
                return scan(d.plaintextApiKey(), t.getQrPayload());
            });
            Future<?> fr = pool.submit(() -> {
                go.await();
                revoke(d.device().getDeviceId());
                return null;
            });
            go.countDown();
            CheckinRecord s = await(fs);
            await(fr);
            pool.shutdownNow();
            assertThat(deviceStatus(d.device().getDeviceId())).isEqualTo("REVOKED");
            if (s.getOutcome() == CheckinOutcome.ACCEPTED) {
                acceptedFirst++;
                assertThat(accepted(t.getTicketId())).isEqualTo(1);
            } else {
                rejected++;
                assertThat(s.getOutcome()).isEqualTo(CheckinOutcome.DEVICE_REVOKED);
                assertThat(accepted(t.getTicketId())).isZero();
            }
            assertThat(scan(d.plaintextApiKey(), freshTicket(1).getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.DEVICE_REVOKED);
        }
        System.out.println("B07-EVIDENCE revoke-vs-scan rounds=25 acceptedBeforeRevoke=" + acceptedFirst + " rejectedAfterRevoke=" + rejected);
    }

    // ------------------------------------------------------------------------------------------ F7-03 / F7-04

    @Test
    void F7_03_authorizationPrecedesReplay() {
        RegisteredDevice a = device(null);
        Ticket t = freshTicket(1);
        UUID key = UUID.randomUUID();
        Instant client = Instant.now();
        CheckinRecord first = submitCheckin.submitCheckin(new SubmitCheckinCommand(a.plaintextApiKey(), t.getQrPayload(), key, client));
        assertThat(first.getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
        long rows = count("SELECT count(*) FROM checkin_records WHERE ticket_id = ?", t.getTicketId());

        CheckinRecord replay = submitCheckin.submitCheckin(new SubmitCheckinCommand(a.plaintextApiKey(), t.getQrPayload(), key, client));
        assertThat(replay.getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
        assertThat(replay.getEntryNo()).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM checkin_records WHERE ticket_id = ?", t.getTicketId())).isEqualTo(rows);

        CheckinRecord unknown = submitCheckin.submitCheckin(new SubmitCheckinCommand("not-a-key", t.getQrPayload(), key, client));
        assertThat(unknown.getOutcome()).isEqualTo(CheckinOutcome.DEVICE_NOT_FOUND);
        assertThat(unknown.getEntryNo()).isNull();
        assertThat(submitCheckin.submitCheckin(new SubmitCheckinCommand(null, t.getQrPayload(), key, client)).getOutcome())
                .isEqualTo(CheckinOutcome.DEVICE_NOT_FOUND);
        assertThat(accepted(t.getTicketId())).isEqualTo(1);
        assertThat(submitCheckin.submitCheckin(new SubmitCheckinCommand(a.plaintextApiKey(), t.getQrPayload(), key, client)).getEntryNo()).isEqualTo(1);

        RegisteredDevice b = device(null);
        assertThatThrownBy(() -> submitCheckin.submitCheckin(new SubmitCheckinCommand(b.plaintextApiKey(), t.getQrPayload(), key, client)))
                .isInstanceOf(CheckinRequestConflictException.class);
        assertThatThrownBy(() -> submitCheckin.submitCheckin(new SubmitCheckinCommand(a.plaintextApiKey(), t.getQrPayload(), key, client.plusSeconds(3))))
                .isInstanceOf(CheckinRequestConflictException.class);
        String otherQr = freshTicket(1).getQrPayload();
        assertThatThrownBy(() -> submitCheckin.submitCheckin(new SubmitCheckinCommand(a.plaintextApiKey(), otherQr, key, client)))
                .isInstanceOf(CheckinRequestConflictException.class);

        revoke(a.device().getDeviceId());
        CheckinRecord afterRevoke = submitCheckin.submitCheckin(new SubmitCheckinCommand(a.plaintextApiKey(), t.getQrPayload(), key, client));
        assertThat(afterRevoke.getOutcome()).isEqualTo(CheckinOutcome.DEVICE_REVOKED);
        assertThat(afterRevoke.getEntryNo()).isNull();
        assertThat(accepted(t.getTicketId())).isEqualTo(1);
    }

    @Test
    void F7_04_unauthenticatedAttemptsDoNotOccupyTheIdentityOfAValidDevice() {
        UUID key = UUID.randomUUID();
        Ticket t = freshTicket(1);
        assertThat(submitCheckin.submitCheckin(new SubmitCheckinCommand("junk", t.getQrPayload(), key, Instant.now())).getOutcome())
                .isEqualTo(CheckinOutcome.DEVICE_NOT_FOUND);
        assertThat(submitCheckin.submitCheckin(new SubmitCheckinCommand("junk2", t.getQrPayload(), key, Instant.now())).getOutcome())
                .isEqualTo(CheckinOutcome.DEVICE_NOT_FOUND);
        assertThat(submitCheckin.submitCheckin(new SubmitCheckinCommand(globalKey(), t.getQrPayload(), key, Instant.now())).getOutcome())
                .isEqualTo(CheckinOutcome.ACCEPTED);
        assertThat(count("SELECT count(*) FROM checkin_records WHERE idempotency_key = ?", key)).isEqualTo(3);
    }

    @Test
    void F7_04_concurrentRequestsNeverProduceAServerErrorOrASecondAdmission() throws Exception {
        for (int round = 0; round < 5; round++) {
            Ticket t = freshTicket(1);
            RegisteredDevice a = device(null), b = device(null);
            UUID key = UUID.randomUUID();
            Instant client = Instant.now();
            ExecutorService pool = Executors.newFixedThreadPool(16);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Object>> all = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                String k = i % 4 == 3 ? b.plaintextApiKey() : a.plaintextApiKey();
                all.add(pool.submit((Callable<Object>) () -> {
                    go.await();
                    try {
                        return submitCheckin.submitCheckin(new SubmitCheckinCommand(k, t.getQrPayload(), key, client));
                    } catch (CheckinRequestConflictException e) {
                        return e;
                    }
                }));
            }
            go.countDown();
            for (Future<Object> f : all) {
                assertThat(await(f)).isInstanceOfAny(CheckinRecord.class, CheckinRequestConflictException.class);
            }
            pool.shutdownNow();
            assertThat(count("SELECT count(*) FROM checkin_records WHERE idempotency_key = ?", key)).isEqualTo(1);
            assertThat(accepted(t.getTicketId())).isEqualTo(1);
        }
    }

    // ------------------------------------------------------------------------------------------ F7-05 [from, until)

    @Test
    void F7_05_exactAdmissionWindowBoundaries() {
        UUID id = device(null).device().getDeviceId();
        Instant from = Instant.now().plusSeconds(10_000).truncatedTo(ChronoUnit.SECONDS), until = from.plusSeconds(3600);
        assertThat(records.tryAccept(request(freshTicket(1), id, from, until, from.minusNanos(1000)))).isEqualTo(AcceptResult.EXPIRED_WINDOW);
        assertThat(records.tryAccept(request(freshTicket(1), id, from, until, from))).isEqualTo(AcceptResult.ACCEPTED);
        assertThat(records.tryAccept(request(freshTicket(1), id, from, until, from.plusNanos(1000)))).isEqualTo(AcceptResult.ACCEPTED);
        assertThat(records.tryAccept(request(freshTicket(1), id, from, until, until.minusNanos(1000)))).isEqualTo(AcceptResult.ACCEPTED);
        assertThat(records.tryAccept(request(freshTicket(1), id, from, until, until))).isEqualTo(AcceptResult.EXPIRED_WINDOW);
        assertThat(records.tryAccept(request(freshTicket(1), id, from, until, until.plusNanos(1000)))).isEqualTo(AcceptResult.EXPIRED_WINDOW);
    }

    // ------------------------------------------------------------------------------------------ F7-06 / F7-15 / D-B07-05

    @Test
    void F7_06_eventStateResults() {
        String key = globalKey();
        assertThat(scan(key, freshTicket(1).getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);

        Ticket cancelled = freshTicket(1);
        cancel(cancelled.getEventId());
        assertThat(scan(key, cancelled.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.EVENT_CANCELLED);

        Ticket draft = freshTicket(1);
        jdbc.update("UPDATE events SET status = 'DRAFT' WHERE event_id = ?", draft.getEventId());
        assertThat(scan(key, draft.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.EVENT_NOT_ACTIVE);

        Ticket completed = freshTicket(1);
        jdbc.update("UPDATE events SET status = 'COMPLETED' WHERE event_id = ?", completed.getEventId());
        assertThat(scan(key, completed.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.EVENT_NOT_ACTIVE);

        Ticket ended = freshTicket(1);
        jdbc.update("UPDATE events SET starts_at = now() - interval '2 hours', ends_at = now() - interval '1 minute' WHERE event_id = ?", ended.getEventId());
        assertThat(scan(key, ended.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.EVENT_NOT_ACTIVE);
    }

    @Test
    void F7_15_onlyIssuedTicketsAreAdmissible() {
        String key = globalKey();
        for (String status : List.of("RESERVED", "CANCELLED", "VOID", "REFUNDED", "TRANSFERRED")) {
            Ticket t = freshTicket(1);
            jdbc.update("UPDATE tickets SET status = ? WHERE ticket_id = ?", status, t.getTicketId());
            assertThat(scan(key, t.getQrPayload()).getOutcome()).as(status).isEqualTo(CheckinOutcome.TICKET_VOIDED);
            assertThat(accepted(t.getTicketId())).as(status).isZero();
        }
        Ticket future = freshTicket(1);
        jdbc.update("ALTER TABLE tickets DROP CONSTRAINT IF EXISTS chk_tickets_status");
        jdbc.update("UPDATE tickets SET status = 'FUTURE_STATUS' WHERE ticket_id = ?", future.getTicketId());
        assertThat(scan(key, future.getQrPayload()).getOutcome()).as("unknown future status").isEqualTo(CheckinOutcome.TICKET_VOIDED);

        Instant now = Instant.now();
        Ticket ghost = freshTicket(1);
        UUID dev = device(null).device().getDeviceId();
        CheckinRecord r = CheckinRecord.builder().ticketId(UUID.randomUUID()).eventId(ghost.getEventId()).deviceId(dev)
                .idempotencyKey(UUID.randomUUID()).serverReceivedAt(now).outcome(CheckinOutcome.ACCEPTED).createdAt(now).build();
        assertThat(records.tryAccept(new AdmissionRequest(r, 1, dev, now.minusSeconds(5), now.plusSeconds(5), now))).isEqualTo(AcceptResult.UNKNOWN_TICKET);
    }

    @Test
    void D_B07_05_eventCancellationAndAdmissionAreConsistentInBothOrders() throws Exception {
        String key = globalKey();
        Ticket a = freshTicket(1);
        cancel(a.getEventId());
        assertThat(scan(key, a.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.EVENT_CANCELLED);

        Ticket b = freshTicket(1);
        assertThat(scan(key, b.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
        cancel(b.getEventId());
        assertThat(accepted(b.getTicketId())).isEqualTo(1);
        assertThat(scan(key, b.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.EVENT_CANCELLED);

        int acceptedBefore = 0, rejectedAfter = 0;
        for (int r = 0; r < 25; r++) {
            Ticket t = freshTicket(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            Future<CheckinRecord> fs = pool.submit(() -> {
                go.await();
                return scan(key, t.getQrPayload());
            });
            Future<?> fc = pool.submit(() -> {
                go.await();
                cancel(t.getEventId());
                return null;
            });
            go.countDown();
            CheckinRecord s = await(fs);
            await(fc);
            pool.shutdownNow();
            assertThat(s.getOutcome()).isIn(CheckinOutcome.ACCEPTED, CheckinOutcome.EVENT_CANCELLED);
            if (s.getOutcome() == CheckinOutcome.ACCEPTED) {
                acceptedBefore++;
            } else {
                rejectedAfter++;
            }
            assertThat(accepted(t.getTicketId())).isEqualTo(s.getOutcome() == CheckinOutcome.ACCEPTED ? 1 : 0);
            assertThat(scan(key, t.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.EVENT_CANCELLED);
        }
        System.out.println("B07-EVIDENCE cancel-vs-scan rounds=25 acceptedBeforeCancel=" + acceptedBefore + " rejectedAfterCancel=" + rejectedAfter);
    }

    // ------------------------------------------------------------------------------------------ duplicates

    @Test
    void CHK_tenDevicesOnAnEntryTwoTicketGiveExactlyTwoAdmissions() throws Exception {
        Ticket t = freshTicket(2);
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<CheckinRecord>> fs = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String k = globalKey();
            fs.add(pool.submit(() -> {
                go.await();
                return scan(k, t.getQrPayload());
            }));
        }
        go.countDown();
        List<CheckinRecord> rs = new ArrayList<>();
        for (Future<CheckinRecord> f : fs) {
            rs.add(await(f));
        }
        pool.shutdownNow();
        assertThat(rs.stream().filter(r -> r.getOutcome() == CheckinOutcome.ACCEPTED).map(CheckinRecord::getEntryNo)).containsExactlyInAnyOrder(1, 2);
        assertThat(rs.stream().filter(r -> r.getOutcome() == CheckinOutcome.DUPLICATE)).hasSize(8);
        assertThat(accepted(t.getTicketId())).isEqualTo(2);
    }

    @Test
    void aReplayIsNeverAnotherAdmission() {
        String key = globalKey();
        Ticket t = freshTicket(1);
        assertThat(scan(key, t.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
        UUID k = UUID.randomUUID();
        Instant c = Instant.now();
        assertThat(submitCheckin.submitCheckin(new SubmitCheckinCommand(key, t.getQrPayload(), k, c)).getOutcome()).isEqualTo(CheckinOutcome.DUPLICATE);
        assertThat(submitCheckin.submitCheckin(new SubmitCheckinCommand(key, t.getQrPayload(), k, c)).getOutcome()).isEqualTo(CheckinOutcome.DUPLICATE);
        assertThat(count("SELECT count(*) FROM checkin_records WHERE idempotency_key = ?", k)).isEqualTo(1);
        assertThat(accepted(t.getTicketId())).isEqualTo(1);
    }

    // ------------------------------------------------------------------------------------------ batch, QR, scope

    @Test
    void F7_13_aBatchKeepsEveryItemIndependent() {
        String key = globalKey();
        Ticket a = freshTicket(1), b = freshTicket(1);
        UUID reused = UUID.randomUUID();
        Instant c = Instant.now();
        submitCheckin.submitCheckin(new SubmitCheckinCommand(key, a.getQrPayload(), reused, c));
        var results = submitCheckin.submitCheckinBatch(List.of(
                new SubmitCheckinCommand(key, b.getQrPayload(), UUID.randomUUID(), c),
                new SubmitCheckinCommand(key, b.getQrPayload(), reused, c),
                new SubmitCheckinCommand(key, "not.a.qr", UUID.randomUUID(), c),
                new SubmitCheckinCommand(key, a.getQrPayload(), reused, c)));
        assertThat(results.get(0).record().getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
        assertThat(results.get(1).error()).isEqualTo("CHECKIN_REQUEST_CONFLICT");
        assertThat(results.get(2).record().getOutcome()).isEqualTo(CheckinOutcome.INVALID_SIGNATURE);
        assertThat(results.get(3).record().getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
        assertThat(accepted(a.getTicketId())).isEqualTo(1);
        assertThat(accepted(b.getTicketId())).isEqualTo(1);
    }

    @Test
    void qrTamperingAndEventScope() {
        String key = globalKey();
        Ticket t = freshTicket(1);
        String[] p = t.getQrPayload().split("\\.", -1);
        List<String> bad = List.of("", " ", "a.b", "a.b.c.d", p[0] + "." + p[1] + ".", p[0] + "." + p[1] + ".AAAA",
                p[0] + ".e30." + p[2], p[0] + "." + p[1] + "x." + p[2], t.getTicketId().toString());
        for (String qr : bad) {
            assertThat(scan(key, qr).getOutcome()).as(qr).isEqualTo(CheckinOutcome.INVALID_SIGNATURE);
        }
        assertThat(accepted(t.getTicketId())).isZero();
        Ticket other = freshTicket(1);
        String scoped = device(t.getEventId()).plaintextApiKey();
        assertThat(scan(scoped, other.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.WRONG_EVENT);
        assertThat(scan(scoped, t.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.ACCEPTED);
    }

    // ------------------------------------------------------------------------------------------ history, revocation facts

    @Test
    void F7_10_historyIsScopedFilteredPagedAndCarriesNoPayload() {
        UUID eventId = newEvent();
        UUID type = newType(eventId, 1).getTicketTypeId();
        RegisteredDevice dev = device(eventId);
        Ticket t1 = ticket(eventId, type), t2 = ticket(eventId, type);
        scan(dev.plaintextApiKey(), t1.getQrPayload());
        scan(dev.plaintextApiKey(), t1.getQrPayload());
        scan(dev.plaintextApiKey(), t2.getQrPayload());
        var all = history.listForEvent(eventId, null, null, null, null, 0, 2);
        assertThat(all.total()).isEqualTo(3);
        assertThat(all.items()).hasSize(2);
        assertThat(history.listForEvent(eventId, "DUPLICATE", null, null, null, 0, 20).items()).hasSize(1);
        assertThat(history.listForEvent(UUID.randomUUID(), null, null, null, null, 0, 20).total()).isZero();
        assertThat(all.items().toString()).doesNotContain(t1.getQrPayload());
        assertThat(history.sessionFor(dev.device().getDeviceId()).orElseThrow().eventId()).isEqualTo(eventId);
    }

    @Test
    void F7_12_repeatedRevocationKeepsTheOriginalFacts() {
        UUID id = device(null).device().getDeviceId();
        revoke(id);
        Instant first = revokedAt(id);
        revoke(id);
        assertThat(revokedAt(id)).isEqualTo(first);
        assertThat(devices.findByDeviceId(id).orElseThrow().getStatus()).isEqualTo(DeviceStatus.REVOKED);
        assertThatThrownBy(() -> revoke(UUID.randomUUID())).isInstanceOf(com.ticketing.checkin.domain.exception.DeviceNotFoundException.class);
    }

    // ------------------------------------------------------------------------------------------ V20 revoked_by (OI: durable actor)

    private String revokedBy(UUID id) {
        return jdbc.queryForObject("SELECT revoked_by FROM checkin_devices WHERE device_id = ?", String.class, id);
    }

    @Test
    void V20_firstRevocationStoresActorAndTimeAndALaterRevocationByAnotherActorChangesNeither() {
        UUID id = device(null).device().getDeviceId();
        assertThat(revokedBy(id)).as("an active device has no revocation actor").isNull();
        revokeUseCase.revokeDevice(new RevokeDeviceCommand(id, "first@example.com"));
        Instant firstAt = revokedAt(id);
        revokeUseCase.revokeDevice(new RevokeDeviceCommand(id, "second@example.com"));
        assertThat(revokedBy(id)).isEqualTo("first@example.com");
        assertThat(revokedAt(id)).isEqualTo(firstAt);
        assertThat(devices.findByDeviceId(id).orElseThrow().getRevokedBy()).isEqualTo("first@example.com");
    }

    @Test
    void V20_legacyRevokedRowsStayUnknownAndTheCheckConstraintRejectsAnActorOnAnActiveDevice() {
        UUID id = device(null).device().getDeviceId();
        assertThatThrownBy(() -> jdbc.update("UPDATE checkin_devices SET revoked_by = 'x@example.com' WHERE device_id = ?", id))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        // a row revoked "before V20" (no actor recorded) is legal and reads back as unknown, not as a guessed value
        jdbc.update("UPDATE checkin_devices SET status = 'REVOKED', revoked_at = now() WHERE device_id = ?", id);
        assertThat(revokedBy(id)).isNull();
        assertThat(devices.findByDeviceId(id).orElseThrow().getRevokedBy()).isNull();
        revokeUseCase.revokeDevice(new RevokeDeviceCommand(id, "late@example.com"));
        assertThat(revokedBy(id)).as("an already-revoked legacy row is not retro-attributed").isNull();
    }

    @Test
    void V20_anOrganizerRevocationOfItsOwnDeviceIsRecordedWithTheOrganizerAsActor() {
        UUID id = device(null).device().getDeviceId();
        revokeUseCase.revokeDevice(new RevokeDeviceCommand(id, ORG));
        assertThat(revokedBy(id)).isEqualTo(ORG);
    }

    // ------------------------------------------------------------------------------------------ V21 revoked_by_user_id

    private UUID revokedByUserId(UUID id) {
        return jdbc.queryForObject("SELECT revoked_by_user_id FROM checkin_devices WHERE device_id = ?", UUID.class, id);
    }

    @Test
    void V21_theStableAccountIdOfTheFirstRevokerIsStoredAlongsideTheEmailAndKeptOnRepeats() {
        UUID id = device(null).device().getDeviceId();
        UUID first = UUID.randomUUID();
        revokeUseCase.revokeDevice(new RevokeDeviceCommand(id, "first@example.com", first));
        revokeUseCase.revokeDevice(new RevokeDeviceCommand(id, "second@example.com", UUID.randomUUID()));
        assertThat(revokedByUserId(id)).isEqualTo(first);
        assertThat(revokedBy(id)).isEqualTo("first@example.com");
        assertThat(devices.findByDeviceId(id).orElseThrow().getRevokedByUserId()).isEqualTo(first);
    }

    @Test
    void V21_aRevocationWithoutAVerifiedIdStoresNullAndNeverFabricatesOne() {
        UUID id = device(null).device().getDeviceId();
        revokeUseCase.revokeDevice(new RevokeDeviceCommand(id, "legacy-token@example.com"));
        assertThat(revokedBy(id)).isEqualTo("legacy-token@example.com");
        assertThat(revokedByUserId(id)).isNull();
    }

    @Test
    void V21_theCheckConstraintRejectsAUserIdOnAnActiveDevice() {
        UUID id = device(null).device().getDeviceId();
        assertThatThrownBy(() -> jdbc.update("UPDATE checkin_devices SET revoked_by_user_id = ? WHERE device_id = ?", UUID.randomUUID(), id))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
