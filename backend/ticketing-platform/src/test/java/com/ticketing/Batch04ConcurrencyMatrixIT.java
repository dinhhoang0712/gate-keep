package com.ticketing;

import com.ticketing.catalog.application.port.ConfirmReservationCommand;
import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.service.ReservationExpiryService;
import com.ticketing.catalog.application.service.WaitlistPromotionService;
import com.ticketing.catalog.infrastructure.persistence.ReservationLockAdapter;
import com.ticketing.payment.domain.model.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * BATCH-04 QA matrix, concurrency level (K): every task is its own transaction/connection over real PostgreSQL; tasks are
 * released together by a latch; outcomes are asserted from committed state read on separate connections. Method names start
 * with the QA test-case id. There is no claim of universal deadlock freedom - only the interleavings exercised here.
 */
class Batch04ConcurrencyMatrixIT extends Batch04ItSupport {

    @Autowired ConfirmReservationUseCase confirm;
    @Autowired WaitlistPromotionService promotion;

    private int paymentStatus(String owner, UUID res) throws Exception {
        return mvc.perform(post("/api/payment/requests").with(buyer(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reservationId\":\"" + res + "\",\"forceOutcome\":\"COMPLETED\"}")).andReturn().getResponse().getStatus();
    }

    private void assertCountersMatchHeldTickets(UUID type) {
        assertThat(reservedCount(type)).as("reserved_count equals RESERVED tickets").isEqualTo(
                db.queryForObject("SELECT count(*) FROM tickets WHERE ticket_type_id=? AND status='RESERVED'", Integer.class, type));
        assertThat(issuedCount(type) + reservedCount(type)).isLessThanOrEqualTo(db.queryForObject("SELECT quota FROM ticket_types WHERE ticket_type_id=?", Integer.class, type));
    }

    // ================================================================================== R02 — quota

    @Test
    void R02_02_interleavedReserveAndCancelNeverLoseACounterUpdate() throws Exception {
        UUID type = openType(1_000, 30, 1);
        List<Callable<Integer>> work = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            String o = email("rc" + i);
            work.add(() -> {
                MvcResult r = reserve(buyer(o), type, 1, null);
                if (r.getResponse().getStatus() != 201) return r.getResponse().getStatus();
                return i_cancel(o, reservationOf(r));
            });
        }
        for (int i = 0; i < 20; i++) { String o = email("keep" + i); work.add(() -> reserveStatus(buyer(o), type, 1)); }
        var results = race(16, work);
        assertThat(results).as(results.toString()).allMatch(x -> x instanceof Integer n && (n == 201 || n == 204 || n == 409));
        assertCountersMatchHeldTickets(type);
        assertThat(reservedCount(type)).isEqualTo(20);
    }

    /** The injected database fault must surface as a failure (exception or 5xx) - never as a successful reservation. */
    private void assertFaulted(java.util.concurrent.Callable<Integer> call) {
        try {
            assertThat(call.call()).as("a faulted write must not look successful").isGreaterThanOrEqualTo(500);
        } catch (Exception expected) {
            assertThat(String.valueOf(expected.getMessage())).contains("qa fault");
        }
    }

    private int i_cancel(String owner, UUID res) throws Exception { return cancelStatus(buyer(owner), res); }

    @Test
    void R02_06_sixtyBuyersOfABundleTypeNeverExceedTheQuota() throws Exception {
        UUID type = openType(1_000, 10, 2);
        List<Callable<Integer>> work = new ArrayList<>();
        for (int i = 0; i < 60; i++) { String o = email("b" + i); work.add(() -> reserveStatus(buyer(o), type, 1)); }
        var results = race(24, work);
        assertThat(count(results, 201)).isEqualTo(5);
        assertThat(results).allMatch(x -> x.equals(201) || x.equals(409));
        assertThat(reservedCount(type)).isEqualTo(10);
        assertCountersMatchHeldTickets(type);
    }

    @Test
    void R02_07_sixtyReserveThenImmediateCancelEndWithZeroReservedAndNoServerError() throws Exception {
        UUID type = openType(1_000, 10, 1);
        List<Callable<Integer>> work = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            String o = email("rc" + i);
            work.add(() -> {
                MvcResult r = reserve(buyer(o), type, 1, null);
                int st = r.getResponse().getStatus();
                if (st == 201) assertThat(cancelStatus(buyer(o), reservationOf(r))).isEqualTo(204);
                return st;
            });
        }
        var results = race(24, work);
        assertThat(results).as(results.toString()).allMatch(x -> x.equals(201) || x.equals(409));
        assertThat(reservedCount(type)).isZero();
        assertCountersMatchHeldTickets(type);
    }

    @Test
    void R02_08_aFailureWhileWritingTheThirdTicketRollsEverythingBack() throws Exception {
        UUID type = openType(1_000, 10, 1);
        String fn = "qa_fail_third_" + type.toString().replace("-", "");
        db.execute("CREATE FUNCTION " + fn + "() RETURNS trigger AS $$ BEGIN IF NEW.ticket_type_id = '" + type + "' AND (SELECT count(*) FROM tickets WHERE reservation_id = NEW.reservation_id) >= 2 THEN RAISE EXCEPTION 'qa fault: third ticket'; END IF; RETURN NEW; END $$ LANGUAGE plpgsql");
        db.execute("CREATE TRIGGER " + fn + " BEFORE INSERT ON tickets FOR EACH ROW EXECUTE FUNCTION " + fn + "()");
        try {
            long outbox = outboxRows();
            assertFaulted(() -> reserveStatus(buyer(email("f")), type, 3));
            assertUntouched(type);
            assertThat(outboxRows()).isEqualTo(outbox);
        } finally {
            db.execute("DROP TRIGGER IF EXISTS " + fn + " ON tickets");
            db.execute("DROP FUNCTION IF EXISTS " + fn + "()");
        }
        assertThat(reserveStatus(buyer(email("ok")), type, 3)).as("nothing stays locked after the fault").isEqualTo(201);
    }

    @Test
    void R02_09_anOutboxFailureRollsBackTheWholeReservation() throws Exception {
        UUID type = openType(1_000, 10, 1);
        String fn = "qa_fail_outbox_" + type.toString().replace("-", "");
        db.execute("CREATE FUNCTION " + fn + "() RETURNS trigger AS $$ BEGIN IF position('" + type + "' in NEW.payload::text) > 0 THEN RAISE EXCEPTION 'qa fault: outbox'; END IF; RETURN NEW; END $$ LANGUAGE plpgsql");
        db.execute("CREATE TRIGGER " + fn + " BEFORE INSERT ON outbox_events FOR EACH ROW EXECUTE FUNCTION " + fn + "()");
        try {
            assertFaulted(() -> reserveStatus(buyer(email("f")), type, 2));
            assertUntouched(type);
        } finally {
            db.execute("DROP TRIGGER IF EXISTS " + fn + " ON outbox_events");
            db.execute("DROP FUNCTION IF EXISTS " + fn + "()");
        }
    }

    // ================================================================================== R03 — expiry races

    @Test
    void R03_12_twoExpiryWorkersOnTheSameHoldReleaseItOnce() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID type = openType(1_000, 5, 1);
            UUID res = hold(email("x"), type, 1);
            CLOCK.now = expiresAt(res).plusSeconds(1);
            var results = race(2, List.<Callable<Object>>of(() -> expiry.releaseIfEligible(res), () -> expiry.releaseIfEligible(res)));
            assertThat(count(results, ReservationExpiryService.Result.RELEASED)).as("round " + round).isEqualTo(1);
            assertThat(reservedCount(type)).isZero();
            assertThat(ticketsIn(res, "CANCELLED")).isEqualTo(1);
        }
    }

    @Test
    void R03_13_expiryRacingConfirmEndsIssuedOrCancelledNeverBoth() throws Exception {
        for (int round = 0; round < 8; round++) {
            UUID type = openType(1_000, 5, 1);
            UUID res = hold(email("x"), type, 1);
            CLOCK.now = expiresAt(res).plusSeconds(1);
            race(2, List.<Callable<Object>>of(() -> expiry.releaseIfEligible(res), () -> { confirm.confirmReservation(new ConfirmReservationCommand(res)); return "c"; }));
            long issued = ticketsIn(res, "ISSUED"), cancelled = ticketsIn(res, "CANCELLED"), held = ticketsIn(res, "RESERVED");
            assertThat(issued + cancelled + held).isEqualTo(1);
            assertThat(held).as("round %d: nothing left half-done".formatted(round)).isZero();
            assertCountersMatchHeldTickets(type);
            assertThat(issuedCount(type)).isEqualTo((int) issued);
        }
    }

    @Test
    void R03_20_expiryRacingPaymentCreationIsConsistentNoLostMoneyNoLostQuota() throws Exception {
        for (int round = 0; round < 8; round++) {
            UUID type = openType(1_000, 5, 1);
            String owner = email("x");
            UUID res = hold(owner, type, 1);
            CLOCK.now = expiresAt(res).minusMillis(1);                    // payment is still allowed at the instant it starts...
            var results = race(2, List.<Callable<Object>>of(() -> paymentStatus(owner, res), () -> expiry.releaseIfEligible(res)));
            long protectedPayment = db.queryForObject("SELECT count(*) FROM payment_requests WHERE reservation_id=? AND status IN ('PENDING','COMPLETED')", Long.class, res);
            long released = ticketsIn(res, "CANCELLED");
            assertThat(protectedPayment > 0 && released > 0).as("round %d: charged and released".formatted(round)).isFalse();
            assertCountersMatchHeldTickets(type);
        }
    }

    // ================================================================================== R04 — account cap under concurrency

    @Test
    void R04_11_R04_12_twoParallelRequestsAtNineHeldAdmitExactlyOneAcrossTypesAndOnTheSameType() throws Exception {
        for (int round = 0; round < 5; round++) {
            String owner = email("c" + round);
            UUID base = openType(1_000, 50, 1), a = openType(1_000, 50, 1), b = openType(1_000, 50, 1);
            assertThat(reserveStatus(buyer(owner), base, 9)).isEqualTo(201);
            assertThat(race(2, List.<Callable<Integer>>of(() -> reserveStatus(buyer(owner), a, 1), () -> reserveStatus(buyer(owner), b, 1)))).containsExactlyInAnyOrder(201, 429);
            assertThat(heldBy(owner)).isEqualTo(10);

            String owner2 = email("s" + round);
            UUID base2 = openType(1_000, 50, 1), same = openType(1_000, 50, 1);
            assertThat(reserveStatus(buyer(owner2), base2, 9)).isEqualTo(201);
            assertThat(race(2, List.<Callable<Integer>>of(() -> reserveStatus(buyer(owner2), same, 1), () -> reserveStatus(buyer(owner2), same, 1)))).containsExactlyInAnyOrder(201, 429);
            assertThat(heldBy(owner2)).isEqualTo(10);
        }
    }

    @Test
    void R04_13_fiveParallelTabsAtEightHeldAdmitExactlyTwo() throws Exception {
        String owner = email("tabs");
        UUID base = openType(1_000, 50, 1), t = openType(1_000, 50, 1);
        assertThat(reserveStatus(buyer(owner), base, 8)).isEqualTo(201);
        List<Callable<Integer>> work = new ArrayList<>();
        for (int i = 0; i < 5; i++) work.add(() -> reserveStatus(buyer(owner), t, 1));
        var results = race(5, work);
        assertThat(count(results, 201)).isEqualTo(2);
        assertThat(count(results, 429)).isEqualTo(3);
        assertThat(heldBy(owner)).isEqualTo(10);
    }

    @Test
    void R04_14_promotionRacingADirectReserveOfTheSameOwnerNeverExceedsTheCap() throws Exception {
        for (int round = 0; round < 4; round++) {
            UUID type = openType(1_000, 20, 1);
            String owner = email("pr" + round), blockerOwner = email("blk");
            UUID blocker = hold(blockerOwner, type, 10);
            UUID other = openType(1_000, 20, 1);
            assertThat(reserveStatus(buyer(owner), other, 8)).isEqualTo(201);            // 8 held elsewhere
            UUID filler = hold(email("fill"), type, 10);                                  // sold out
            assertThat(joinWaitlist(owner, type, 2).getResponse().getStatus()).isEqualTo(201);
            assertThat(cancelStatus(buyer(blockerOwner), blocker)).isEqualTo(204);        // 10 free, queue head wants 2
            UUID entry = db.queryForObject("SELECT entry_id FROM waitlist_entries WHERE ticket_type_id=? AND lower(owner_email)=lower(?)", UUID.class, type, owner);
            race(2, List.<Callable<Object>>of(() -> promotion.promote(entry), () -> reserveStatus(buyer(owner), other, 2)));
            assertThat(heldBy(owner)).as("round %d".formatted(round)).isLessThanOrEqualTo(10);
            assertCountersMatchHeldTickets(type); assertCountersMatchHeldTickets(other);
        }
    }

    @Test
    void R04_16_theAccountLockKeyUsesTheNormalisedOwnerAndDifferentOwnersGetDifferentKeys() {
        assertThat(ReservationLockAdapter.accountKey("a@x.com")).isEqualTo(ReservationLockAdapter.accountKey("a@x.com"));
        assertThat(ReservationLockAdapter.accountKey("a@x.com")).isNotEqualTo(ReservationLockAdapter.accountKey("b@x.com"));
        // the service passes trim+lowercase: upper/lower/space variants reach the very same key
        assertThat(ReservationLockAdapter.accountKey("User@X.com".trim().toLowerCase())).isEqualTo(ReservationLockAdapter.accountKey(" user@x.com ".trim().toLowerCase()));
    }

    @Test
    void R04_17_twoDifferentOwnersWhoseLockKeysCollideAreSerialisedWithoutDeadlockAndBothSucceed() throws Exception {
        Map<Integer, String> seen = new HashMap<>();
        String a = null, b = null;
        for (int i = 0; i < 400_000 && a == null; i++) {
            String e = "coll" + i + "@x.com";
            String prev = seen.put(ReservationLockAdapter.accountKey(e), e);
            if (prev != null) { a = prev; b = e; }
        }
        assertThat(a).as("a 32-bit key collision exists within 400k emails (birthday bound)").isNotNull();
        final String ownerA = a, ownerB = b;
        UUID t1 = openType(1_000, 50, 1), t2 = openType(1_000, 50, 1);
        var results = race(2, List.<Callable<Integer>>of(() -> reserveStatus(buyer(ownerA), t1, 3), () -> reserveStatus(buyer(ownerB), t2, 3)));
        assertThat(results).containsExactly(201, 201);
        assertThat(heldBy(ownerA)).isEqualTo(3);
        assertThat(heldBy(ownerB)).isEqualTo(3);
    }

    @Test
    void R04_18_aHeldAccountLockOfOneOwnerDoesNotBlockAnotherOwner() throws Exception {
        UUID type = openType(1_000, 50, 1);
        String busy = email("busy"), free = email("free");
        // hold busy's advisory lock on a separate connection for the duration of the call
        try (var c = db.getDataSource().getConnection()) {
            c.setAutoCommit(false);
            try (var st = c.createStatement()) {
                st.execute("SELECT pg_advisory_xact_lock(" + 0x0B04_0001 + ", " + ReservationLockAdapter.accountKey(busy) + ")");
                long t0 = System.nanoTime();
                assertThat(reserveStatus(buyer(free), type, 1)).isEqualTo(201);
                assertThat(Duration.ofNanos(System.nanoTime() - t0)).as("independent owner is not delayed").isLessThan(Duration.ofSeconds(3));
            }
            c.rollback();
        }
    }

    // ================================================================================== R05 — cancel races

    @Test
    void R05_13_R05_14_paymentCreationRacingBuyerCancelNeverBothWinRepeated() throws Exception {
        for (int round = 0; round < 40; round++) {
            UUID type = openType(1_000, 5, 1);
            String owner = email("pc");
            UUID res = hold(owner, type, 1);
            var results = race(2, List.<Callable<Integer>>of(() -> paymentStatus(owner, res), () -> cancelStatus(buyer(owner), res)));
            long protectedPayments = db.queryForObject("SELECT count(*) FROM payment_requests WHERE reservation_id=? AND status IN ('PENDING','COMPLETED')", Long.class, res);
            long cancelled = ticketsIn(res, "CANCELLED");
            assertThat(results).as("round " + round).noneMatch(x -> x instanceof Throwable || (x instanceof Integer n && n >= 500));
            assertThat(protectedPayments > 0 && cancelled > 0).as("round %d".formatted(round)).isFalse();
        }
    }

    @Test
    void R05_15_buyerCancelRacingTheExpiryJobReleasesOnce() throws Exception {
        for (int round = 0; round < 8; round++) {
            UUID type = openType(1_000, 5, 1);
            String owner = email("x");
            UUID res = hold(owner, type, 1);
            CLOCK.now = expiresAt(res).plusSeconds(1);
            var results = race(2, List.<Callable<Object>>of(() -> cancelStatus(buyer(owner), res), () -> expiry.releaseIfEligible(res)));
            assertThat(results.get(0)).isEqualTo(204);
            assertThat(reservedCount(type)).as("round " + round).isZero();
            assertThat(ticketsIn(res, "CANCELLED")).isEqualTo(1);
        }
    }

    @Test
    void R05_16_buyerCancelRacingConfirmIsConsistent() throws Exception {
        for (int round = 0; round < 8; round++) {
            UUID type = openType(1_000, 5, 1);
            String owner = email("x");
            UUID res = hold(owner, type, 1);
            race(2, List.<Callable<Object>>of(() -> cancelStatus(buyer(owner), res), () -> { confirm.confirmReservation(new ConfirmReservationCommand(res)); return "c"; }));
            assertThat(ticketsIn(res, "RESERVED")).isZero();
            assertThat(ticketsIn(res, "ISSUED") + ticketsIn(res, "CANCELLED")).isEqualTo(1);
            assertCountersMatchHeldTickets(type);
        }
    }

    @Test
    void DET_05_aCancelOfferedByTheDetailButOvertakenByAPaymentIsRefusedWith409() throws Exception {
        String owner = email("d");
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(owner, type, 1);
        assertThat(detail(owner, res).get("canCancel").asBoolean()).isTrue();
        payment(res, PaymentStatus.PENDING);                     // a payment starts after the page was rendered
        assertThat(cancelStatus(buyer(owner), res)).isEqualTo(409);
        assertThat(ticketsIn(res, "RESERVED")).isEqualTo(1);
    }

    // ================================================================================== INT — integration races

    @Test
    void INT_01_aSingleUseCouponGoesToExactlyOneOfTwoConcurrentBuyers() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID event = publishedEvent();
            UUID type = type(event, 10_000, 20, 1);
            coupon(event, "RACE", "FIXED", 100, 1);
            var results = race(2, List.<Callable<Integer>>of(() -> reserve(buyer(email("a")), type, 1, "RACE").getResponse().getStatus(),
                    () -> reserve(buyer(email("b")), type, 1, "RACE").getResponse().getStatus()));
            assertThat(results).containsExactlyInAnyOrder(201, 400);
            assertThat(redeemed("RACE", event)).isEqualTo(1);
        }
    }

    @Test
    void INT_03_leavingRacingPromotionDoesNotDeadlockAndEndsConsistent() throws Exception {
        for (int round = 0; round < 4; round++) {
            UUID type = openType(1_000, 2, 1);
            String blockerOwner = email("blk"), q = email("q");
            UUID blocker = hold(blockerOwner, type, 2);
            assertThat(joinWaitlist(q, type, 2).getResponse().getStatus()).isEqualTo(201);
            assertThat(cancelStatus(buyer(blockerOwner), blocker)).isEqualTo(204);
            UUID entry = db.queryForObject("SELECT entry_id FROM waitlist_entries WHERE ticket_type_id=? AND lower(owner_email)=lower(?)", UUID.class, type, q);
            race(2, List.<Callable<Object>>of(() -> promotion.promote(entry),
                    () -> mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/waitlist/" + entry).with(buyer(q))).andReturn().getResponse().getStatus()));
            String status = db.queryForObject("SELECT status FROM waitlist_entries WHERE entry_id=?", String.class, entry);
            assertThat(status).isIn("CANCELLED", "OFFERED", "EXPIRED");
            assertCountersMatchHeldTickets(type);
            if (status.equals("CANCELLED")) assertThat(reservedCount(type)).isZero();
        }
    }

    @Test
    void INT_07_directReserveRacingPromotionOverTheSameQuotaNeverOversells() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID type = openType(1_000, 2, 1);
            String blockerOwner = email("blk"), q = email("q");
            UUID blocker = hold(blockerOwner, type, 2);
            assertThat(joinWaitlist(q, type, 2).getResponse().getStatus()).isEqualTo(201);
            assertThat(cancelStatus(buyer(blockerOwner), blocker)).isEqualTo(204);
            UUID entry = db.queryForObject("SELECT entry_id FROM waitlist_entries WHERE ticket_type_id=? AND lower(owner_email)=lower(?)", UUID.class, type, q);
            race(2, List.<Callable<Object>>of(() -> promotion.promote(entry), () -> reserveStatus(buyer(email("direct")), type, 2)));
            assertThat(reservedCount(type)).as("round " + round).isLessThanOrEqualTo(2);
            assertCountersMatchHeldTickets(type);
        }
    }

    @Test
    void INT_08_eventCancellationRacingAReserveLeavesNoHoldThatSurvivesTheCancel() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID event = publishedEvent();
            UUID type = type(event, 1_000, 10, 1);
            var results = race(2, List.<Callable<Object>>of(() -> reserveStatus(buyer(email("r")), type, 1),
                    () -> mvc.perform(patch("/api/event/" + event).with(org()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"CANCELLED\",\"cancelReason\":\"qa\"}")).andReturn().getResponse().getStatus()));
            assertThat(results.get(1)).isEqualTo(200);
            assertThat(db.queryForObject("SELECT status FROM events WHERE event_id=?", String.class, event)).isEqualTo("CANCELLED");
            // a hold created before the cancel is released by the cleanup sweep; none can be created after it
            for (UUID r : db.queryForList("SELECT DISTINCT reservation_id FROM tickets WHERE ticket_type_id=? AND status='RESERVED'", UUID.class, type)) {
                assertThat(expiry.releaseIfEligible(r)).isEqualTo(ReservationExpiryService.Result.RELEASED);
            }
            assertThat(reservedCount(type)).isZero();
            assertThat(reserveStatus(buyer(email("after")), type, 1)).isEqualTo(409);
        }
    }

    @Test
    void INT_17_aGuestInvitationRacingAReserveForTheLastTicketNeverOversells() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID event = publishedEvent();
            UUID type = type(event, 1_000, 1, 1);
            String guestEmail = email("guest");
            var results = race(2, List.<Callable<Object>>of(() -> reserveStatus(buyer(email("r")), type, 1),
                    () -> mvc.perform(post("/api/manage/events/" + event + "/guests").with(org()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"ticketTypeId\":\"" + type + "\",\"guests\":[{\"name\":\"G\",\"email\":\"" + guestEmail + "\"}]}")).andReturn().getResponse().getStatus()));
            assertThat(issuedCount(type) + reservedCount(type)).as("round " + round).isEqualTo(1);
            assertThat(count(results, 201)).isEqualTo(1);
            assertCountersMatchHeldTickets(type);
        }
    }

    @Test
    void INT_18_aMixedWorkloadOfEveryEntryPointFinishesWithConsistentCounters() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 5_000, 40, 1);
        coupon(event, "MIX", "FIXED", 100, 1000);
        List<Callable<Object>> work = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            final int n = i; final String o = email("m" + i);
            work.add(() -> {
                MvcResult r = reserve(buyer(o), type, 1 + n % 3, n % 4 == 0 ? "MIX" : null);
                if (r.getResponse().getStatus() != 201) return r.getResponse().getStatus();
                UUID res = reservationOf(r);
                switch (n % 4) {
                    case 0 -> cancelStatus(buyer(o), res);
                    case 1 -> paymentStatus(o, res);
                    case 2 -> { CLOCK.now = expiresAt(res); }
                    default -> detail(o, res);
                }
                return 201;
            });
        }
        var results = race(24, work);
        assertThat(results).as(results.toString()).noneMatch(x -> x instanceof Throwable);
        assertThat(results).as(results.toString()).allMatch(x -> x instanceof Integer n && (n == 201 || n == 409 || n == 429));
        CLOCK.now = java.time.Instant.now();
        assertCountersMatchHeldTickets(type);
        assertThat(db.queryForObject("SELECT count(*) FROM coupons WHERE event_id=? AND redeemed_count < 0", Long.class, event)).isZero();
    }
}
