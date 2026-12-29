package com.ticketing;

import com.ticketing.checkin.application.port.CheckinAnalytics;
import com.ticketing.checkin.application.service.GetCheckinAnalyticsApplicationService;
import com.ticketing.reporting.application.EventAnalyticsService;
import com.ticketing.reporting.application.EventReportService;
import com.ticketing.reporting.application.EventReportService.EventReport;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.StringWriter;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BATCH-11 reporting correctness on an isolated PostgreSQL (no Kafka, no Spring context, never a shared database). A hand-built dataset with
 * KNOWN numbers (documented in docs/qa/batch-11/expected-metrics.md) is inserted through SQL; every figure the reporting services return is
 * compared with the expected constant, and with an independent reconciliation query / Java oracle that does not share code with the services.
 *
 * Dataset (VND, one event E):
 *   R1 MOCK COMPLETED   type A x2                 200000   gross 200000
 *   R2 FREE COMPLETED   type A x1 (100% coupon)        0   gross 100000  discount 100000
 *   R3 MOCK COMPLETED   type B bundle(2) x1        10001   gross  10001  (tickets 5001 + 5000)
 *   R4 VNPAY_SANDBOX REFUNDED         type A x1   100000   gross 100000  (ticket REFUNDED)
 *   R5 VNPAY_SANDBOX REFUND_REQUIRED  type A x1   100000   gross 100000  (ticket VOID)
 *   R6 MOCK FAILED, R7 MOCK PENDING   type A x1 each (never money)
 *   one GUEST ticket (price 0)
 */
class Batch11ReportingIT {

    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
    static JdbcTemplate jdbc;
    static EventReportService report;
    static EventAnalyticsService analytics;
    static GetCheckinAnalyticsApplicationService checkin;

    static UUID event, draft, typeA, typeB, deviceOn, deviceOff;
    static UUID t1, t2, tFree, tB1, tB2, tRefunded, tVoid, tGuest;
    static Instant r1CompletedAt;

    @BeforeAll
    static void start() {
        pg.start();
        Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()));
        report = new EventReportService(jdbc);
        analytics = new EventAnalyticsService(jdbc);
        checkin = new GetCheckinAnalyticsApplicationService(jdbc);
        seed();
    }

    @AfterAll
    static void stop() {
        pg.stop();
    }

    // ---------------------------------------------------------------- dataset

    static UUID newEvent(String name, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO events(event_id, name, venue, starts_at, ends_at, status, organizer_id) VALUES (?,?,?,?,?,?,?)", id, name, "Nhà hát Lớn Hà Nội",
                Timestamp.from(Instant.now().plus(10, ChronoUnit.DAYS)), Timestamp.from(Instant.now().plus(11, ChronoUnit.DAYS)), status, "ban.to.chuc@example.com");
        return id;
    }

    static UUID newType(UUID ev, String name, long price, int bundle) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO ticket_types(ticket_type_id, event_id, name, price_cents, quota, valid_from, valid_until, bundle_size) VALUES (?,?,?,?,?,?,?,?)",
                id, ev, name, price, 100, Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)), Timestamp.from(Instant.now().plus(11, ChronoUnit.DAYS)), bundle);
        return id;
    }

    static UUID ticket(UUID ev, UUID type, UUID reservation, String status, String source, long price, String holder, UUID coupon) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO tickets(ticket_id, ticket_type_id, event_id, holder_name, holder_email, status, reservation_id, issued_at, valid_from, valid_until,
                                    source, price_cents, coupon_id, owner_email, root_ticket_id)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, id, type, ev, holder, "khach@example.com", status, reservation,
                "ISSUED".equals(status) || "REFUNDED".equals(status) || "VOID".equals(status) ? Timestamp.from(Instant.now()) : null,
                Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)), Timestamp.from(Instant.now().plus(11, ChronoUnit.DAYS)), source, price, coupon,
                "khach@example.com", id);
        return id;
    }

    static void payment(UUID reservation, String provider, String env, String status, long amount, Instant completedAt, Instant refundedAt) {
        boolean vnpay = "VNPAY".equals(provider);
        jdbc.update("""
                INSERT INTO payment_requests(payment_request_id, reservation_id, amount_cents, status, provider, provider_environment, txn_ref, provider_created_at,
                                             pay_expires_at, completed_at, refunded_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """, UUID.randomUUID(), reservation, amount, status, provider, env, vnpay ? "TXN" + reservation.toString().substring(0, 8) : null,
                vnpay ? "20261201000000" : null, vnpay ? Timestamp.from(Instant.now().plus(1, ChronoUnit.DAYS)) : null,
                completedAt == null ? null : Timestamp.from(completedAt), refundedAt == null ? null : Timestamp.from(refundedAt));
    }

    static long record(UUID ticket, UUID ev, UUID device, String outcome, Instant client, Instant server) {
        return jdbc.queryForObject("""
                INSERT INTO checkin_records(ticket_id, event_id, device_id, idempotency_key, client_checkin_at, server_received_at, outcome, entry_no)
                VALUES (?,?,?,?,?,?,?,?) RETURNING id
                """, Long.class, ticket, ev, device, UUID.randomUUID(), client == null ? null : Timestamp.from(client), Timestamp.from(server), outcome,
                "ACCEPTED".equals(outcome) ? 1 : null);
    }

    static UUID device(UUID ev, String label) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO checkin_devices(device_id, label, event_id, api_key_hash) VALUES (?,?,?,?)", id, label, ev, UUID.randomUUID().toString());
        return id;
    }

    static void seed() {
        event = newEvent("Đêm nhạc Hà Nội mùa thu", "PUBLISHED");
        draft = newEvent("Sự kiện nháp", "DRAFT");
        typeA = newType(event, "Vé thường", 100_000, 1);
        typeB = newType(event, "Combo đôi", 10_001, 2);
        UUID coupon = UUID.randomUUID();
        // R1 completed exactly at 00:30 Asia/Ho_Chi_Minh, two days ago = 17:30Z the day before (the AC-RPT-05-03 timezone-boundary case).
        LocalDate hcmToday = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        r1CompletedAt = hcmToday.minusDays(2).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant().plus(30, ChronoUnit.MINUTES);
        Instant recent = Instant.now().minus(1, ChronoUnit.HOURS);

        UUID r1 = UUID.randomUUID(), r2 = UUID.randomUUID(), r3 = UUID.randomUUID(), r4 = UUID.randomUUID(), r5 = UUID.randomUUID(), r6 = UUID.randomUUID(), r7 = UUID.randomUUID();
        t1 = ticket(event, typeA, r1, "ISSUED", "PURCHASE", 100_000, "Nguyễn Văn An", null);
        t2 = ticket(event, typeA, r1, "ISSUED", "PURCHASE", 100_000, "=SUM(1,1)", null);
        payment(r1, "MOCK", "MOCK_SIMULATED", "COMPLETED", 200_000, r1CompletedAt, null);
        tFree = ticket(event, typeA, r2, "ISSUED", "PURCHASE", 0, "Trần Thị Bình", coupon);
        payment(r2, "FREE", "FREE", "COMPLETED", 0, recent, null);
        tB1 = ticket(event, typeB, r3, "ISSUED", "PURCHASE", 5_001, "Lê Hoàng, Cường", null);
        tB2 = ticket(event, typeB, r3, "ISSUED", "PURCHASE", 5_000, "Lê Hoàng, Cường", null);
        payment(r3, "MOCK", "MOCK_SIMULATED", "COMPLETED", 10_001, recent, null);
        tRefunded = ticket(event, typeA, r4, "REFUNDED", "PURCHASE", 100_000, "Phạm Dũng", null);
        payment(r4, "VNPAY", "VNPAY_SANDBOX", "REFUNDED", 100_000, recent.minus(3, ChronoUnit.HOURS), recent);
        tVoid = ticket(event, typeA, r5, "VOID", "PURCHASE", 100_000, "Võ Thị Em", null);
        payment(r5, "VNPAY", "VNPAY_SANDBOX", "REFUND_REQUIRED", 100_000, recent, null);
        ticket(event, typeA, r6, "CANCELLED", "PURCHASE", 100_000, "Hủy thanh toán", null);
        payment(r6, "MOCK", "MOCK_SIMULATED", "FAILED", 100_000, recent, null);
        ticket(event, typeA, r7, "RESERVED", "PURCHASE", 100_000, "Đang giữ chỗ", null);
        payment(r7, "MOCK", "MOCK_SIMULATED", "PENDING", 100_000, null, null);
        tGuest = ticket(event, typeA, null, "ISSUED", "GUEST", 0, "Khách mời", null);

        deviceOn = device(event, "Cổng A - online");
        deviceOff = device(event, "Cổng B - offline");
        Instant now = Instant.now();
        record(t1, event, deviceOn, "ACCEPTED", now.minusSeconds(100), now.minusSeconds(100));
        long offlineAccepted = record(t2, event, deviceOff, "ACCEPTED", now.minusSeconds(900), now.minusSeconds(300));
        record(tGuest, event, deviceOn, "ACCEPTED", now.minusSeconds(80), now.minusSeconds(80));
        record(tRefunded, event, deviceOn, "ACCEPTED", now.minusSeconds(7200), now.minusSeconds(7200)); // admitted, then refunded
        long duplicate = record(t1, event, deviceOff, "DUPLICATE", now.minusSeconds(4000), now.minusSeconds(400));
        record(tVoid, event, deviceOn, "TICKET_VOIDED", now.minusSeconds(50), now.minusSeconds(50));
        record(null, event, deviceOn, "DEVICE_REVOKED", null, now.minusSeconds(40));
        record(tB1, event, deviceOn, "EVENT_NOT_ACTIVE", now.minusSeconds(30), now.minusSeconds(30));
        // an attempt whose event could not be verified carries no event_id and must never reach this event's numbers
        record(null, null, deviceOn, "INVALID_SIGNATURE", null, now.minusSeconds(20));

        UUID designation = UUID.randomUUID(), batch = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO offline_designations(designation_id, event_id, device_id, authority_epoch, state, resolution, granted_by, granted_at, state_changed_at,
                                                 closed_at, closed_by, closure_evidence_kind, closure_evidence_ref)
                VALUES (?,?,?,1,'CLOSED','RECONCILED','ban.to.chuc@example.com',?,?,?,?,'E1','evidence')
                """, designation, event, deviceOff, Timestamp.from(now.minusSeconds(5000)), Timestamp.from(now), Timestamp.from(now), "ban.to.chuc@example.com");
        jdbc.update("INSERT INTO offline_sync_batches(batch_id, designation_id, device_id, items_digest, item_count, first_received_at) VALUES (?,?,?,?,3,?)",
                batch, designation, deviceOff, "d".repeat(64), Timestamp.from(now.minusSeconds(300)));
        // client 900s before the server for the accepted one, 3600s for the conflict, 5s AFTER the server (clock skew) for the observation
        observation(designation, batch, deviceOff, 1, "ADMISSION", "PROVISIONAL_ADMIT", t2, now.minusSeconds(900), now.minusSeconds(300), "ACCEPTED", offlineAccepted);
        observation(designation, batch, deviceOff, 2, "ADMISSION", "PROVISIONAL_ADMIT", t1, now.minusSeconds(4000), now.minusSeconds(400), "DUPLICATE", duplicate);
        observation(designation, batch, deviceOff, 3, "OBSERVATION", "PROVISIONAL_DENY", null, now.minusSeconds(295), now.minusSeconds(300), "RECORDED", null);
    }

    static void observation(UUID designation, UUID batch, UUID device, long seq, String kind, String decision, UUID ticket, Instant client, Instant server,
                            String outcome, Long recordId) {
        jdbc.update("""
                INSERT INTO offline_observations(idempotency_key, designation_id, device_id, event_id, authority_epoch, offline_seq, kind, local_decision, request_fingerprint,
                                                 ticket_id, client_checkin_at, server_received_at, batch_id, authoritative_outcome, checkin_record_id)
                VALUES (?,?,?,?,1,?,?,?,?,?,?,?,?,?,?)
                """, UUID.randomUUID(), designation, device, event, seq, kind, decision, "f".repeat(64), ticket, Timestamp.from(client), Timestamp.from(server), batch,
                outcome, recordId);
    }

    // ---------------------------------------------------------------- financial metrics

    @Test
    void financialTotalsMatchTheExpectedDatasetAndAnIndependentReconciliation() {
        EventReport r = report.report(event);
        var t = r.totals();
        assertThat(t.grossSalesCents()).isEqualTo(510_001);
        assertThat(t.couponDiscountCents()).isEqualTo(100_000);        // only R2; a bundle's uneven split (5001/5000) is NOT a discount
        assertThat(t.collectedCents()).isEqualTo(410_001);             // R1+R2+R3+R4+R5, history is not rewritten by the refund
        assertThat(t.refundedCents()).isEqualTo(100_000);              // R4 only: R5 is an unconfirmed obligation
        assertThat(t.refundRequiredCents()).isEqualTo(100_000);
        assertThat(t.refundRequiredCount()).isEqualTo(1);
        assertThat(t.netRevenueCents()).isEqualTo(310_001);            // collected - refunded
        assertThat(t.grossSalesCents() - t.couponDiscountCents()).isEqualTo(t.collectedCents()); // gross - discount = collected
        assertThat(t.collectedCents() - t.refundedCents()).isEqualTo(t.netRevenueCents());
        assertThat(r.currency()).isEqualTo("VND");

        // D-05 (b): simulated and real money are separate; this dataset has no production money at all
        assertThat(r.revenue().realNetCents()).isZero();
        assertThat(r.revenue().simulatedNetCents()).isEqualTo(310_001);
        assertThat(r.revenue().unknownNetCents()).isZero();
        assertThat(r.revenue().realNetCents() + r.revenue().simulatedNetCents() + r.revenue().unknownNetCents()).isEqualTo(t.netRevenueCents());

        // failed / pending are listed but never money
        assertThat(r.payments()).anySatisfy(p -> {
            assertThat(p.status()).isEqualTo("FAILED");
            assertThat(p.grossCents()).isZero();
        });
        assertThat(r.payments().stream().mapToLong(p -> p.count()).sum()).isEqualTo(7); // every payment exactly once

        // independent oracle: plain SQL sums over payment_requests only, no join to tickets (so no fan-out is possible)
        Map<String, Object> o = jdbc.queryForMap("""
                SELECT sum(amount_cents) FILTER (WHERE status IN ('COMPLETED','REFUND_REQUIRED','REFUNDED')) AS collected,
                       sum(amount_cents) FILTER (WHERE status = 'REFUNDED') AS refunded,
                       count(*) AS n FROM payment_requests WHERE reservation_id IN (SELECT reservation_id FROM tickets WHERE event_id = ?)
                """, event);
        assertThat(((Number) o.get("collected")).longValue()).isEqualTo(t.collectedCents());
        assertThat(((Number) o.get("refunded")).longValue()).isEqualTo(t.refundedCents());
        assertThat(((Number) o.get("n")).longValue()).isEqualTo(7);
    }

    @Test
    void ticketCountsKeepReservationIssuedVoidedAndRefundedApart() {
        var t = report.report(event).totals();
        assertThat(t.eligibleNow()).isEqualTo(6);          // t1,t2,tFree,tB1,tB2,tGuest
        assertThat(t.guestTickets()).isEqualTo(1);
        assertThat(t.refunded()).isEqualTo(1);
        assertThat(t.voided()).isEqualTo(1);
        long issuedRows = jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id = ? AND status = 'ISSUED'", Long.class, event);
        assertThat(t.eligibleNow()).isEqualTo(issuedRows);  // independent count
        // RESERVED / CANCELLED are not tickets issued and never in eligible
    }

    @Test
    void noShowUsesOnlyCurrentlyEligibleTickets() {
        var t = report.report(event).totals();
        assertThat(t.checkedIn()).isEqualTo(4);        // t1, t2, guest and the since-refunded ticket were admitted once
        assertThat(t.attendedEligible()).isEqualTo(3); // the refunded one is no longer eligible
        assertThat(t.noShow()).isEqualTo(t.eligibleNow() - 3);
    }

    @Test
    void reportOfAnEventWithNoDataIsAllZerosNotNullOrAnError() {
        UUID empty = newEvent("Sự kiện trống", "PUBLISHED");
        EventReport r = report.report(empty);
        assertThat(r.totals().collectedCents()).isZero();
        assertThat(r.totals().netRevenueCents()).isZero();
        assertThat(r.totals().noShow()).isZero();
        assertThat(r.payments()).isEmpty();
        CheckinAnalytics c = checkin.getAnalytics(empty);
        assertThat(c.scanAttempts()).isZero();
        assertThat(c.attendanceRate()).isNull(); // 0 / 0 is "no rate", never 0% and never a division error
        assertThat(c.offlineSync().latencyP95Seconds()).isNull();
    }

    // ---------------------------------------------------------------- csv

    @Test
    void csvExportDefusesFormulasAndCarriesNoSecrets() throws Exception {
        StringWriter attendees = new StringWriter();
        report.writeAttendeesCsv(event, attendees);
        String csv = attendees.toString();
        assertThat(csv).contains("'=SUM(1,1)").doesNotContain(",=SUM").contains("\"Lê Hoàng, Cường\"");
        assertThat(csv.toLowerCase()).doesNotContain("qr").doesNotContain("api_key").doesNotContain("token");
        StringWriter pays = new StringWriter();
        report.writePaymentsCsv(event, pays);
        assertThat(pays.toString().split("\r\n")).hasSize(1 + 7); // header + each payment once
        assertThat(pays.toString()).contains("VNPAY").contains("MOCK").contains("FREE");
    }

    // ---------------------------------------------------------------- check-in analytics

    @Test
    void checkinAnalyticsSeparatesAttemptsUniqueTicketsOnlineOfflineAndRejections() {
        CheckinAnalytics c = checkin.getAnalytics(event);
        assertThat(c.scanAttempts()).isEqualTo(8);              // the event-less INVALID_SIGNATURE row is excluded
        assertThat(c.attemptsByOutcome()).containsEntry("ACCEPTED", 4L).containsEntry("DUPLICATE", 1L).containsEntry("TICKET_VOIDED", 1L)
                .containsEntry("DEVICE_REVOKED", 1L).containsEntry("EVENT_NOT_ACTIVE", 1L).doesNotContainKey("INVALID_SIGNATURE");
        assertThat(c.acceptedEntries()).isEqualTo(4);
        assertThat(c.uniqueAcceptedTickets()).isEqualTo(4);
        assertThat(c.acceptedOffline()).isEqualTo(1);           // only the record an offline observation resolved to
        assertThat(c.acceptedOnline()).isEqualTo(3);
        assertThat(c.acceptedOnline() + c.acceptedOffline()).isEqualTo(c.acceptedEntries());
        assertThat(c.duplicateAttempts()).isEqualTo(1);
        assertThat(c.rejectedAttempts()).isEqualTo(3);          // every outcome except ACCEPTED/DUPLICATE: nothing falls between the buckets
        assertThat(c.acceptedEntries() + c.duplicateAttempts() + c.rejectedAttempts()).isEqualTo(c.scanAttempts());
        assertThat(c.eligibleTickets()).isEqualTo(6);
        assertThat(c.attendedEligibleTickets()).isEqualTo(3);
        assertThat(c.attendanceRate()).isEqualByComparingTo(new BigDecimal("0.5000")); // 3 / 6
        assertThat(c.deviceBacklogObservable()).isFalse();
    }

    @Test
    void deviceStatisticsAddUpToTheEventTotals() {
        CheckinAnalytics c = checkin.getAnalytics(event);
        assertThat(c.devices()).hasSize(2);
        assertThat(c.devices().stream().mapToLong(d -> d.scanAttempts()).sum()).isEqualTo(c.scanAttempts());
        assertThat(c.devices().stream().mapToLong(d -> d.accepted()).sum()).isEqualTo(c.acceptedEntries());
        assertThat(c.devices().stream().mapToLong(d -> d.acceptedOffline()).sum()).isEqualTo(c.acceptedOffline());
        var off = c.devices().stream().filter(d -> d.deviceId().equals(deviceOff)).findFirst().orElseThrow();
        assertThat(off.label()).isEqualTo("Cổng B - offline");
        assertThat(off.accepted()).isEqualTo(1);
        assertThat(off.duplicate()).isEqualTo(1);
        assertThat(off.rejected()).isZero();
    }

    @Test
    void offlineSyncReportsConflictsAndLatencyOnlyForWhatReachedTheServer() {
        var s = checkin.getAnalytics(event).offlineSync();
        assertThat(s.observationsSynced()).isEqualTo(3);
        assertThat(s.admissionsProvisionallyAdmitted()).isEqualTo(2);
        assertThat(s.confirmedAccepted()).isEqualTo(1);
        assertThat(s.conflicts()).isEqualTo(1);                 // provisional admit that the server answered DUPLICATE: NOT a check-in
        assertThat(s.negativeLatencyCount()).isEqualTo(1);      // client clock ahead of the server, clamped to 0 in the stats
        assertThat(s.latencyMaxSeconds()).isEqualTo(3600.0);
        assertThat(s.latencyP50Seconds()).isEqualTo(600.0);
        assertThat(s.latencyP95Seconds()).isEqualTo(3300.0);    // percentile_cont over [0, 600, 3600]
        assertThat(s.latencyAvgSeconds()).isEqualTo(1400.0);
    }

    @Test
    void timelineBucketsByMinOfClientAndServerTimeAndRejectsAnOutOfRangeBucket() {
        var timeline = new com.ticketing.checkin.application.service.GetCheckinTimelineApplicationService(jdbc);
        assertThatThrownBy(() -> timeline.getTimeline(event, 0)).isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
        assertThatThrownBy(() -> timeline.getTimeline(event, 1441)).isInstanceOf(ResponseStatusException.class);
        var buckets = timeline.getTimeline(event, 15);
        assertThat(buckets).isSortedAccordingTo((a, b) -> a.bucketStart().compareTo(b.bucketStart()));
        assertThat(buckets.stream().mapToLong(b -> b.accepted()).sum()).isEqualTo(4);
        assertThat(buckets.stream().mapToLong(b -> b.duplicate()).sum()).isEqualTo(1);
        assertThat(buckets.stream().mapToLong(b -> b.rejected()).sum()).isEqualTo(3);
    }

    // ---------------------------------------------------------------- analytics series

    @Test
    void dailySeriesIsBucketedByLocalDayZeroFilledAndItsTotalsEqualTheSumOfTheDays() {
        var hcm = analytics.analytics(event, 7, "Asia/Ho_Chi_Minh", false);
        var utc = analytics.analytics(event, 7, "UTC", false);
        assertThat(hcm.daily()).hasSize(7);
        assertThat(hcm.daily().get(0).date()).isLessThan(hcm.daily().get(6).date());

        String hcmDay = r1CompletedAt.atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate().toString();
        String utcDay = r1CompletedAt.atZone(ZoneId.of("UTC")).toLocalDate().toString();
        assertThat(hcmDay).isNotEqualTo(utcDay); // the whole point of the fixture: 17:30Z is the next day at +07
        assertThat(day(hcm, hcmDay).revenueCents()).isEqualTo(200_000);
        assertThat(day(hcm, hcmDay).ticketsSold()).isEqualTo(2);
        assertThat(day(utc, utcDay).revenueCents()).isEqualTo(200_000);
        assertThat(day(utc, utcDay).ticketsSold()).isEqualTo(2);

        // totals = sum of days, in both zones, and equal the report's collected / refunded for the same payments
        for (var a : List.of(hcm, utc)) {
            assertThat(a.totals().collectedCents()).isEqualTo(a.daily().stream().mapToLong(d -> d.revenueCents()).sum());
            assertThat(a.totals().refundedCents()).isEqualTo(a.daily().stream().mapToLong(d -> d.refundedCents()).sum());
            assertThat(a.totals().netCents()).isEqualTo(a.totals().collectedCents() - a.totals().refundedCents());
            assertThat(a.totals().collectedCents()).isEqualTo(410_001);
            assertThat(a.totals().refundedCents()).isEqualTo(100_000);
            assertThat(a.totals().ticketsSold()).isEqualTo(2 + 2 + 1 + 1); // R1 x2, R3 x2, R4 x1, R5 x1 (R2 is FREE; the guest has no payment)
            assertThat(a.totals().freeTickets()).isEqualTo(1);              // R2: a free order is not a "paid ticket"
            assertThat(a.currency()).isEqualTo("VND");
            assertThat(a.asOf()).isNotNull();
        }
    }

    @Test
    void periodComparisonCoversTheImmediatelyPrecedingWindowOfTheSameLength() {
        var a = analytics.analytics(event, 7, "Asia/Ho_Chi_Minh", true);
        assertThat(a.previousTotals()).isNotNull();
        assertThat(a.previousTotals().collectedCents()).isZero(); // the dataset has nothing older than 7 days
        assertThat(analytics.analytics(event, 7, "Asia/Ho_Chi_Minh", false).previousTotals()).isNull();
    }

    @Test
    void analyticsRejectsAnUnsupportedRangeOrTimezone() {
        assertThatThrownBy(() -> analytics.analytics(event, 8, "UTC", false)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> analytics.analytics(event, 7, "Mars/Olympus", false)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void viewsAreDeduplicatedPerViewId_andOnlyOpenPublishedEventsCount() {
        UUID ev = newEvent("Đếm lượt xem", "PUBLISHED");
        UUID x = UUID.randomUUID(), y = UUID.randomUUID();
        assertThat(analytics.recordView(ev, x)).isTrue();
        assertThat(analytics.recordView(ev, x)).isFalse(); // retry of the same view
        assertThat(analytics.recordView(ev, y)).isTrue();  // a reload is a new view
        assertThat(analytics.recordView(ev, null)).isTrue(); // legacy client without a viewId: counted, cannot be deduplicated
        var a = analytics.analytics(ev, 7, "Asia/Ho_Chi_Minh", false);
        assertThat(a.views()).isEqualTo(3);
        assertThat(a.totals().views()).isEqualTo(2); // the daily series only knows views that carried a viewId
        assertThatThrownBy(() -> analytics.recordView(draft, UUID.randomUUID())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> analytics.recordView(UUID.randomUUID(), UUID.randomUUID())).isInstanceOf(ResponseStatusException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_views WHERE event_id = ?", Long.class, draft)).isZero();
    }

    private static EventAnalyticsService.Day day(EventAnalyticsService.Analytics a, String date) {
        return a.daily().stream().filter(d -> d.date().equals(date)).findFirst().orElseThrow();
    }
}
