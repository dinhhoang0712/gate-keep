package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.ticketing.catalog.application.port.ConfirmReservationCommand;
import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.service.ReservationExpiryService;
import com.ticketing.catalog.application.service.WaitlistPromotionService;
import com.ticketing.payment.domain.model.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * WP04-QA01 closure suite: the remaining mandatory scenarios of the recovered design catalog (R01-07, R03-05, R03-10, R05-09,
 * R05-25, DET-07, DET-10, INT-09, INT-11..14) and the real-HTTP Guest-under-waitlist-priority verification (AC-GST-01-05, GST-*).
 * Real Spring Security chain + controllers + PostgreSQL 16 Testcontainer; method names start with the case id for mechanical mapping.
 */
class Batch04ClosureIT extends Batch04ItSupport {

    @Autowired WaitlistPromotionService promotion;
    @Autowired ConfirmReservationUseCase confirm;
    @Autowired CancelReservationUseCase cancelUseCase;

    private int guests(UUID event, UUID type, int n) throws Exception {
        StringBuilder g = new StringBuilder();
        for (int i = 0; i < n; i++) g.append(i > 0 ? "," : "").append("{\"name\":\"G").append(i).append("\",\"email\":\"").append(email("guest")).append("\"}");
        return mvc.perform(post("/api/manage/events/" + event + "/guests").with(org()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ticketTypeId\":\"" + type + "\",\"guests\":[" + g + "]}")).andReturn().getResponse().getStatus();
    }
    private String entryStatus(UUID type, String owner) {
        return db.queryForObject("SELECT status FROM waitlist_entries WHERE ticket_type_id=? AND lower(owner_email)=lower(?)", String.class, type, owner);
    }

    // ------------------------------------------------------------------ Guest under waitlist priority, real HTTP (F04-13 / AC-GST-01-05)
    @Test
    void GST_01_aGuestInvitationThatWouldTakeQuotaOwedToTheWaitlistIs409AndChangesNothing() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 3, 1);
        String holder = email("h"), queued = email("q");
        UUID blocker = hold(holder, type, 3);                                       // type is full: the buyer may join the waitlist
        assertThat(joinWaitlist(queued, type, 2).getResponse().getStatus()).isEqualTo(201);
        assertThat(cancelStatus(buyer(holder), blocker)).isEqualTo(204);           // 3 free, 2 of them owed to the waiting entry
        long outbox = outboxRows();
        assertThat(guests(event, type, 2)).as("2 guests would leave 1 < the 2 owed to the waitlist").isEqualTo(409);
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE ticket_type_id=? AND status='ISSUED'", Long.class, type)).isZero();
        assertThat(issuedCount(type)).isZero();
        assertThat(reservedCount(type)).isZero();
        assertThat(outboxRows()).as("nothing published on rejection").isEqualTo(outbox);
        assertThat(entryStatus(type, queued)).as("waitlist entry untouched").isEqualTo("WAITING");
    }

    @Test
    void GST_02_aGuestInvitationThatFitsAfterTheWaitlistShareSucceedsAndTheEntryStaysWaiting() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 3, 1);
        String holder = email("h"), queued = email("q");
        UUID blocker = hold(holder, type, 3);
        assertThat(joinWaitlist(queued, type, 2).getResponse().getStatus()).isEqualTo(201);
        assertThat(cancelStatus(buyer(holder), blocker)).isEqualTo(204);
        assertThat(guests(event, type, 1)).as("3 free - 2 owed = 1 available").isEqualTo(201);
        assertThat(issuedCount(type)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT count(*) FROM tickets WHERE ticket_type_id=? AND status='ISSUED'", Long.class, type)).isEqualTo(1);
        assertThat(entryStatus(type, queued)).isEqualTo("WAITING");
        assertThat(guests(event, type, 1)).as("the rest is owed to the waitlist").isEqualTo(409);
        assertThat(issuedCount(type)).isEqualTo(1);
    }

    @Test
    void GST_03_withoutAnyWaitingEntryGuestsMayTakeEverythingThatIsLeft() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 3, 1);
        assertThat(guests(event, type, 3)).isEqualTo(201);
        assertThat(issuedCount(type)).isEqualTo(3);
        assertThat(guests(event, type, 1)).as("quota exhausted").isEqualTo(409);
    }

    // ------------------------------------------------------------------ FR-RES-01
    @Test
    void R01_07_physicalTicketsNotBundlesAreComparedWithTheRemainingQuota() throws Exception {
        UUID type = openType(1_000, 3, 2);                                          // 3 physical tickets left
        assertThat(reserveStatus(buyer(email("b")), type, 2)).as("2 bundles = 4 tickets > 3").isEqualTo(409);
        assertUntouched(type);
        assertThat(reserveStatus(buyer(email("b")), type, 1)).as("1 bundle = 2 tickets fits").isEqualTo(201);
        assertThat(reservedCount(type)).isEqualTo(2);
    }

    // ------------------------------------------------------------------ FR-RES-03
    @Test
    void R03_05_afterAnExpiryReleasesTheQuotaThePromotionOffersItToTheFittingWaitingEntry() throws Exception {
        UUID type = openType(1_000, 2, 1);
        String holder = email("h"), queued = email("q");
        UUID res = hold(holder, type, 2);
        assertThat(joinWaitlist(queued, type, 2).getResponse().getStatus()).isEqualTo(201);
        CLOCK.now = expiresAt(res);                                                  // exclusive boundary: now == expiresAt is expired
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.RELEASED);
        UUID entry = db.queryForObject("SELECT entry_id FROM waitlist_entries WHERE ticket_type_id=? AND lower(owner_email)=lower(?)", UUID.class, type, queued);
        assertThat(promotion.promote(entry)).isTrue();
        assertThat(entryStatus(type, queued)).isEqualTo("OFFERED");
        assertThat(heldBy(queued)).isEqualTo(2);
        assertThat(reservedCount(type)).isEqualTo(2);
    }

    @Test
    void R03_10_aPendingPaymentPastItsOwnDeadlineStillProtectsTheHoldUntilItIsVerifiedFailed() throws Exception {
        UUID type = openType(1_000, 2, 1);
        UUID res = hold(email("p"), type, 1);
        payment(res, PaymentStatus.PENDING);
        db.update("UPDATE payment_requests SET pay_expires_at=? WHERE reservation_id=?", java.sql.Timestamp.from(CLOCK.now.minusSeconds(60)), res);
        CLOCK.now = expiresAt(res).plusSeconds(600);
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.SKIPPED_PROTECTED);
        assertThat(reservedCount(type)).isEqualTo(1);
        db.update("UPDATE payment_requests SET status='FAILED', completed_at=now() WHERE reservation_id=?", res);   // the verified outcome arrives
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.RELEASED);
        assertThat(reservedCount(type)).isZero();
    }

    // ------------------------------------------------------------------ FR-RES-05
    @Test
    void R05_09_anAdminWhoDoesNotOwnTheReservationGetsTheSame404AsAnyoneElse() throws Exception {
        String owner = email("o");
        UUID type = openType(1_000, 2, 1);
        UUID res = hold(owner, type, 1);
        assertThat(cancelStatus(as(email("adm"), "ADMIN"), res)).isEqualTo(404);
        assertThat(reservedCount(type)).isEqualTo(1);
        assertThat(heldBy(owner)).isEqualTo(1);
        assertThat(cancelStatus(buyer(owner), res)).isEqualTo(204);
    }

    @Test
    void R05_25_aFailureAfterTheTicketsWereMarkedCancelledRollsTheWholeCancelBack() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 5, 1);
        coupon(event, "RB25", "FIXED", 100, 5);
        String owner = email("o");
        MvcResult r = reserve(buyer(owner), type, 2, "RB25");
        UUID res = reservationOf(r);
        String fn = "qa_fail_cancel_" + type.toString().replace("-", "");
        db.execute("CREATE FUNCTION " + fn + "() RETURNS trigger AS $$ BEGIN IF NEW.reserved_count < OLD.reserved_count THEN RAISE EXCEPTION 'qa fault: counter step'; END IF; RETURN NEW; END $$ LANGUAGE plpgsql");
        db.execute("CREATE TRIGGER " + fn + " BEFORE UPDATE ON ticket_types FOR EACH ROW WHEN (OLD.ticket_type_id = '" + type + "') EXECUTE FUNCTION " + fn + "()");
        try {
            try { assertThat(cancelStatus(buyer(owner), res)).isGreaterThanOrEqualTo(500); }
            catch (Exception expected) { assertThat(String.valueOf(expected.getMessage())).contains("qa fault"); }
            assertThat(ticketsIn(res, "RESERVED")).as("tickets restored by the rollback").isEqualTo(2);
            assertThat(reservedCount(type)).isEqualTo(2);
            assertThat(redeemed("RB25", event)).as("coupon redemption untouched").isEqualTo(1);
        } finally {
            db.execute("DROP TRIGGER IF EXISTS " + fn + " ON ticket_types");
            db.execute("DROP FUNCTION IF EXISTS " + fn + "()");
        }
        assertThat(cancelStatus(buyer(owner), res)).as("nothing stays locked after the fault").isEqualTo(204);
        assertThat(reservedCount(type)).isZero();
        assertThat(redeemed("RB25", event)).isZero();
    }

    // ------------------------------------------------------------------ Detail API
    @Test
    void DET_07_aReservationWhoseTicketsWereTransferredVoidedOrRefundedIsFulfilledNotCancelled() throws Exception {
        String owner = email("d");
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(owner, type, 3);
        List<UUID> ids = db.queryForList("SELECT ticket_id FROM tickets WHERE reservation_id=? ORDER BY id", UUID.class, res);
        String[] to = {"TRANSFERRED", "VOID", "REFUNDED"};
        for (int i = 0; i < 3; i++) db.update("UPDATE tickets SET status=? WHERE ticket_id=?", to[i], ids.get(i));
        JsonNode d = detail(owner, res);
        assertThat(d.get("status").asText()).isEqualTo("FULFILLED");
        assertThat(d.get("canCancel").asBoolean()).isFalse();
        assertThat(d.get("canPay").asBoolean()).isFalse();
        assertThat(d.get("physicalTicketCount").asInt()).isEqualTo(3);
        assertThat(d.get("totalCents").asLong()).isEqualTo(3_000);
        assertThat(cancelStatus(buyer(owner), res)).as("a fulfilled reservation cannot be cancelled").isEqualTo(409);
    }

    @Test
    void DET_10_aDetailReadWhileTheHoldIsBeingCancelledIsNeverAMixOfBothStates() throws Exception {
        for (int round = 0; round < 15; round++) {
            String owner = email("d" + round);
            UUID type = openType(1_000, 5, 1);
            UUID res = hold(owner, type, 2);
            var results = race(2, List.<Callable<Object>>of(() -> cancelStatus(buyer(owner), res), () -> {
                JsonNode d = detail(owner, res);
                return d.get("status").asText() + "/" + d.get("canCancel").asBoolean() + "/" + d.get("canPay").asBoolean() + "/" + d.get("physicalTicketCount").asInt();
            }));
            assertThat(results.get(0)).isEqualTo(204);
            assertThat(results.get(1).toString()).as("round " + round).isIn("HELD/true/true/2", "CANCELLED/false/false/2");
        }
    }

    // ------------------------------------------------------------------ integration with event / payment
    @Test
    void INT_09_anEventDateChangeRacingAReserveStaysConsistentWithTheTicketHistoryLock() throws Exception {
        for (int round = 0; round < 8; round++) {
            UUID event = publishedEvent();
            UUID type = type(event, 1_000, 10, 1);
            Instant oldStart = db.queryForObject("SELECT starts_at FROM events WHERE event_id=?", java.sql.Timestamp.class, event).toInstant();
            Instant newStart = oldStart.plus(Duration.ofDays(1)), newEnd = newStart.plusSeconds(7200);
            var results = race(2, List.<Callable<Object>>of(() -> reserveStatus(buyer(email("r")), type, 1), () -> mvc.perform(patch("/api/event/" + event).with(org())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"startsAt\":\"" + newStart + "\",\"endsAt\":\"" + newEnd + "\"}")).andReturn().getResponse().getStatus()));
            assertThat(results.get(0)).as(results.toString()).isIn(201, 409);
            assertThat(results.get(1)).as(results.toString()).isIn(200, 409);
            Instant nowStart = db.queryForObject("SELECT starts_at FROM events WHERE event_id=?", java.sql.Timestamp.class, event).toInstant();
            assertThat(nowStart).as("the stored schedule matches the edit result").isEqualTo(results.get(1).equals(200) ? newStart : oldStart);
            assertThat(reservedCount(type)).isEqualTo((int) tickets(type));
            if (results.get(1).equals(200)) assertThat(tickets(type)).as("an accepted edit never leaves a hold made under the old schedule unless the reserve came after it").isLessThanOrEqualTo(1);
        }
    }

    @Test
    void INT_11_INT_12_aCompletedPaymentOnACancelledEventIsRecordedForRefundNothingIsIssuedAndTheHoldIsThenReleasable() throws Exception {
        String owner = email("p");
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 5, 1);
        UUID res = hold(owner, type, 1);
        payment(res, PaymentStatus.COMPLETED);
        db.update("UPDATE events SET status='CANCELLED' WHERE event_id=?", event);
        confirm.confirmReservation(new ConfirmReservationCommand(res));              // must not throw (RB-1 branch)
        assertThat(ticketsIn(res, "ISSUED")).isZero();
        assertThat(issuedCount(type)).isZero();
        assertThat(db.queryForObject("SELECT status FROM payment_requests WHERE reservation_id=?", String.class, res)).isEqualTo("REFUND_REQUIRED");
        assertThat(db.queryForObject("SELECT amount_cents FROM payment_requests WHERE reservation_id=?", Long.class, res)).isEqualTo(1_000);
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.RELEASED);
        assertThat(reservedCount(type)).isZero();
        assertThat(db.queryForObject("SELECT status FROM payment_requests WHERE reservation_id=?", String.class, res)).as("obligation preserved after release").isEqualTo("REFUND_REQUIRED");
    }

    @Test
    void INT_13_aPaymentCompletedDeliveredTwiceIssuesTheTicketsOnce() throws Exception {
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(email("p"), type, 2);
        payment(res, PaymentStatus.COMPLETED);
        confirm.confirmReservation(new ConfirmReservationCommand(res));
        confirm.confirmReservation(new ConfirmReservationCommand(res));
        assertThat(ticketsIn(res, "ISSUED")).isEqualTo(2);
        assertThat(issuedCount(type)).isEqualTo(2);
        assertThat(reservedCount(type)).isZero();
        assertThat(tickets(type)).isEqualTo(2);
    }

    @Test
    void INT_14_aPaymentFailedDeliveredTwiceReleasesTheHoldOnce() throws Exception {
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(email("p"), type, 2);
        payment(res, PaymentStatus.FAILED);
        cancelUseCase.cancelReservation(new CancelReservationCommand(res, "payment failed"));
        cancelUseCase.cancelReservation(new CancelReservationCommand(res, "payment failed"));
        assertThat(ticketsIn(res, "CANCELLED")).isEqualTo(2);
        assertThat(reservedCount(type)).as("released once, never negative").isZero();
    }
}
