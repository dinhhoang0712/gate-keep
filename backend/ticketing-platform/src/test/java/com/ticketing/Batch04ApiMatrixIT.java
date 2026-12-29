package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.ticketing.catalog.application.service.ReservationExpiryService;
import com.ticketing.catalog.application.service.WaitlistPromotionService;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.shared.security.CurrentAuthority;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * BATCH-04 QA matrix, HTTP/PostgreSQL level (design groups R01, R02, R03, R04, R05, DET, QTE, AUT). One method per QA test case
 * not already proven by an existing, named test; method names start with the test-case id. See docs/qa/batch-04.
 */
class Batch04ApiMatrixIT extends Batch04ItSupport {

    @Autowired WaitlistPromotionService promotion;

    // ================================================================================== R01 — reserve

    @Test
    void R01_02_theReservationResponseHasTheContractedShapeAndNoQrPayload() throws Exception {
        UUID type = openType(10_001, 5, 2);
        MvcResult r = reserve(buyer(email("s")), type, 2, null);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        JsonNode b = body(r);
        assertThat(b.fieldNames()).toIterable().contains("reservationId", "tickets", "totalCents", "discountCents");
        assertThat(b.get("tickets")).hasSize(4);
        assertThat(b.get("totalCents").asLong()).isEqualTo(20_002);
        assertThat(r.getResponse().getContentAsString()).doesNotContain("qrPayload\":\"").doesNotContain("\"qrPayload\":\"e");
        b.get("tickets").forEach(t -> assertThat(t.path("qrPayload").isNull() || t.path("qrPayload").isMissingNode()).isTrue());
    }

    @Test
    void R01_03_aLaterPriceChangeDoesNotTouchTheHeldTicketsPrice() throws Exception {
        UUID type = openType(10_000, 5, 1);
        UUID res = hold(email("p"), type, 1);
        db.update("UPDATE ticket_types SET price_cents = 99_000 WHERE ticket_type_id=?", type);
        assertThat(db.queryForObject("SELECT price_cents FROM tickets WHERE reservation_id=?", Long.class, res)).isEqualTo(10_000L);
    }

    @Test
    void R01_05_anUnverifiedBuyerOnASoldOutTypeIs403() throws Exception {
        UUID type = openType(1_000, 1, 1);
        hold(email("w"), type, 1);
        String owner = email("unv"); unverified(owner);
        assertThat(reserveStatus(buyer(owner), type, 1)).isEqualTo(403);
    }

    @Test
    void R01_08_exactlyTheRemainingQuotaIsGrantedAndLeavesNone() throws Exception {
        UUID type = openType(1_000, 4, 1);
        assertThat(reserveStatus(buyer(email("a")), type, 4)).isEqualTo(201);
        assertThat(4 - issuedCount(type) - reservedCount(type)).isZero();
    }

    @Test
    void R01_10_aMalformedOrForgedJwtIs401() throws Exception {
        UUID type = openType(1_000, 5, 1);
        MvcResult r = mvc.perform(post("/api/ticket-types/" + type + "/reservations").header("Authorization", "Bearer not.a.jwt")
                .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":99}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(401);
        assertUntouched(type);
    }

    @Test
    void R01_12_whenIdentityIsDownReserveIs503AndChangesNothing() throws Exception {
        UUID type = openType(1_000, 5, 1);
        when(authority.resolve(any())).thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(reserveStatus(buyer(email("down")), type, 1)).isEqualTo(503);
        assertUntouched(type);
    }

    @Test
    void R01_15_aMalformedTicketTypeIdIs400() throws Exception {
        MvcResult r = mvc.perform(post("/api/ticket-types/not-a-uuid/reservations").with(buyer(email("b"))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":1,\"holderName\":\"H\",\"holderEmail\":\"h@example.com\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void R01_18_aClosedWindowIsJudgedBeforeTheCap() throws Exception {
        String owner = email("cap");
        assertThat(reserveStatus(buyer(owner), openType(1_000, 50, 1), 10)).isEqualTo(201);
        UUID event = publishedEvent();
        UUID closed = type(event, 1_000, 5, 1);
        closeSalesWindow(event);
        assertThat(reserveStatus(buyer(owner), closed, 1)).as("window 409 precedes cap 429").isEqualTo(409);
    }

    @Test
    void R01_19_aMissingTicketTypeIsJudgedBeforeTheCap() throws Exception {
        String owner = email("cap");
        assertThat(reserveStatus(buyer(owner), openType(1_000, 50, 1), 10)).isEqualTo(201);
        assertThat(reserveStatus(buyer(owner), UUID.randomUUID(), 1)).as("404 precedes cap 429").isEqualTo(404);
    }

    @Test
    void R01_21_shortQuotaWithAWaitlistEntryIs409AndTheEntryIsUntouched() throws Exception {
        UUID type = openType(1_000, 1, 1);
        hold(email("first"), type, 1);
        String queued = email("queued");
        assertThat(joinWaitlist(queued, type, 1).getResponse().getStatus()).isEqualTo(201);
        assertThat(reserveStatus(buyer(email("late")), type, 1)).isEqualTo(409);
        assertThat(db.queryForObject("SELECT status FROM waitlist_entries WHERE ticket_type_id=? AND lower(owner_email)=lower(?)", String.class, type, queued)).isEqualTo("WAITING");
    }

    @Test
    void R01_23_aWaitlistEntryThatCannotFitDoesNotBlockAnOrdinaryBuyer() throws Exception {
        UUID type = openType(1_000, 3, 1);
        String a = email("a");
        UUID resA = hold(a, type, 2);
        hold(email("c"), type, 1);                                  // sold out
        assertThat(joinWaitlist(email("q"), type, 3).getResponse().getStatus()).isEqualTo(201); // wants 3
        assertThat(cancelStatus(buyer(a), resA)).isEqualTo(204);    // 2 free: the entry (3) cannot be served
        assertThat(reserveStatus(buyer(email("ordinary")), type, 1)).as("not blocked by an entry that cannot fit").isEqualTo(201);
    }

    @Test
    void R01_24_aFromWaitlistFlagInTheBodyCannotSkipThePriorityRule() throws Exception {
        UUID type = openType(1_000, 1, 1);
        String first = email("first");
        UUID res = hold(first, type, 1);
        assertThat(joinWaitlist(email("q"), type, 1).getResponse().getStatus()).isEqualTo(201);
        assertThat(cancelStatus(buyer(first), res)).isEqualTo(204);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("quantity", 1); m.put("holderName", "H"); m.put("holderEmail", "h@example.com"); m.put("fromWaitlist", true);
        assertThat(reserveRaw(buyer(email("sneak")), type, m).getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void R01_26_anExhaustedCouponIs400() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_000, 5, 1);
        coupon(event, "ONE", "FIXED", 100, 1);
        assertThat(reserve(buyer(email("a")), type, 1, "ONE").getResponse().getStatus()).isEqualTo(201);
        assertThat(reserve(buyer(email("b")), type, 1, "ONE").getResponse().getStatus()).isEqualTo(400);
        assertThat(redeemed("ONE", event)).isEqualTo(1);
    }

    @Test
    void R01_27_aCouponScopedToAnotherTicketTypeIs400() throws Exception {
        UUID event = publishedEvent();
        UUID t1 = type(event, 10_000, 5, 1);
        UUID t2 = type(event, 10_000, 5, 1);
        coupon(event, "ONLYT2", "FIXED", 100, 5, t2);
        assertThat(reserve(buyer(email("a")), t1, 1, "ONLYT2").getResponse().getStatus()).isEqualTo(400);
        assertUntouched(t1);
        assertThat(reserve(buyer(email("a")), t2, 1, "ONLYT2").getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void R01_28_anInactiveOrExpiredCouponIs400() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_000, 5, 1);
        UUID off = coupon(event, "OFF", "FIXED", 100, 5);
        deactivate(event, off);
        coupon(event, "OLD", "FIXED", 100, 5);
        db.update("UPDATE coupons SET valid_from = now() - interval '2 day', valid_until = now() - interval '1 day' WHERE event_id=? AND code='OLD'", event);
        assertThat(reserve(buyer(email("a")), type, 1, "OFF").getResponse().getStatus()).isEqualTo(400);
        assertThat(reserve(buyer(email("a")), type, 1, "OLD").getResponse().getStatus()).isEqualTo(400);
        assertUntouched(type);
    }

    @Test
    void R01_29_quotaIsJudgedBeforeACouponProblem() throws Exception {
        UUID type = openType(1_000, 1, 1);
        assertThat(reserve(buyer(email("a")), type, 2, "NOSUCH").getResponse().getStatus()).as("409 quota precedes 400 coupon").isEqualTo(409);
    }

    @Test
    void R01_31_clientSuppliedPricesAreIgnored() throws Exception {
        UUID type = openType(10_000, 5, 1);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("quantity", 1); m.put("holderName", "H"); m.put("holderEmail", "h@example.com");
        m.put("priceCents", 1); m.put("totalCents", 1);
        MvcResult r = reserveRaw(buyer(email("p")), type, m);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(r).get("totalCents").asLong()).isEqualTo(10_000);
    }

    @Test
    void R01_32_aHolderEmailDifferentFromTheBuyerStillBelongsToTheJwtSubject() throws Exception {
        UUID type = openType(1_000, 5, 1);
        String owner = email("o");
        UUID res = hold(owner, type, 1);
        assertThat(db.queryForObject("SELECT owner_email FROM tickets WHERE reservation_id=? LIMIT 1", String.class, res)).isEqualTo(owner);
        assertThat(db.queryForObject("SELECT holder_email FROM tickets WHERE reservation_id=? LIMIT 1", String.class, res)).isEqualTo("holder@example.com");
    }

    @Test
    void R01_36_anEventThatHasEndedIs409() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 5, 1);
        db.update("UPDATE events SET starts_at = now() - interval '3 day', ends_at = now() - interval '2 day' WHERE event_id=?", event);
        assertThat(reserveStatus(buyer(email("late")), type, 1)).isEqualTo(409);
        assertUntouched(type);
    }

    @Test
    void R01_37_aCancelledEventIs409() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 1_000, 5, 1);
        db.update("UPDATE events SET status='CANCELLED' WHERE event_id=?", event);
        assertThat(reserveStatus(buyer(email("c")), type, 1)).isEqualTo(409);
        assertUntouched(type);
    }

    @Test
    void R01_38_badQuantitiesAre400() throws Exception {
        UUID type = openType(1_000, 20, 1);
        for (String q : new String[] {"0", "11", "-1", "1.5", "\"a\""}) {
            MvcResult r = mvc.perform(post("/api/ticket-types/" + type + "/reservations").with(buyer(email("v"))).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"quantity\":" + q + ",\"holderName\":\"H\",\"holderEmail\":\"h@example.com\"}")).andReturn();
            assertThat(r.getResponse().getStatus()).as("quantity=" + q).isEqualTo(400);
        }
        assertUntouched(type);
    }

    @Test
    void R01_39_blankHolderNameOrBadHolderEmailIs400() throws Exception {
        UUID type = openType(1_000, 5, 1);
        for (String b : new String[] {"{\"quantity\":1,\"holderName\":\" \",\"holderEmail\":\"h@example.com\"}", "{\"quantity\":1,\"holderName\":\"H\",\"holderEmail\":\"nope\"}"}) {
            assertThat(mvc.perform(post("/api/ticket-types/" + type + "/reservations").with(buyer(email("v"))).contentType(MediaType.APPLICATION_JSON).content(b))
                    .andReturn().getResponse().getStatus()).isEqualTo(400);
        }
    }

    @Test
    void R01_40_aCouponCodeLongerThan40CharactersIs400() throws Exception {
        UUID type = openType(1_000, 5, 1);
        assertThat(reserve(buyer(email("v")), type, 1, "X".repeat(41)).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void R01_41_authenticationIsJudgedBeforeTheBodyAndTheBodyBeforeEmailVerification() throws Exception {
        UUID type = openType(1_000, 5, 1);
        String bad = "{\"quantity\":0}";
        assertThat(mvc.perform(post("/api/ticket-types/" + type + "/reservations").contentType(MediaType.APPLICATION_JSON).content(bad)).andReturn().getResponse().getStatus()).isEqualTo(401);
        String owner = email("unv"); unverified(owner);
        assertThat(mvc.perform(post("/api/ticket-types/" + type + "/reservations").with(buyer(owner)).contentType(MediaType.APPLICATION_JSON).content(bad)).andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    // ================================================================================== R02 — inventory integrity

    @Test
    void R02_04_whenIssuedPlusReservedEqualsQuotaReserveIs409() throws Exception {
        UUID type = openType(1_000, 3, 1);
        db.update("UPDATE ticket_types SET issued_count = 2 WHERE ticket_type_id=?", type);
        hold(email("a"), type, 1);
        assertThat(reserveStatus(buyer(email("b")), type, 1)).isEqualTo(409);
        assertThat(tickets(type)).isEqualTo(1);
    }

    @Test
    void R02_10_theDatabaseItselfRejectsCounterStatesThatBreakTheInvariants() throws Exception {
        UUID type = openType(1_000, 3, 1);
        for (String sql : new String[] {
                "UPDATE ticket_types SET reserved_count = 4 WHERE ticket_type_id=?",   // reserved > quota
                "UPDATE ticket_types SET reserved_count = -1 WHERE ticket_type_id=?",  // reserved < 0
                "UPDATE ticket_types SET issued_count = -1 WHERE ticket_type_id=?"}) { // issued < 0
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> db.update(sql, type), sql);
        }
    }

    // ================================================================================== R03 — expiry

    @Test
    void R03_08_aFailedPaymentDoesNotProtectALapsedHold() throws Exception {
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(email("f"), type, 1);
        payment(res, PaymentStatus.FAILED);
        CLOCK.now = expiresAt(res).plusSeconds(1);
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.RELEASED);
        assertThat(reservedCount(type)).isZero();
    }

    @Test
    void R03_09_refundRequiredNoLongerProtectsAnUnfulfilledHoldButItsPaymentRowIsPreserved() throws Exception {
        // Approved decision D-15' (supersedes the original design cell "protected"): the obligation lives in payment_requests.
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(email("r"), type, 1);
        payment(res, PaymentStatus.REFUND_REQUIRED);
        CLOCK.now = expiresAt(res).plusSeconds(1);
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.RELEASED);
        assertThat(db.queryForObject("SELECT status FROM payment_requests WHERE reservation_id=?", String.class, res)).isEqualTo("REFUND_REQUIRED");
        assertThat(expiry.releaseIfEligible(res)).as("exactly once").isEqualTo(ReservationExpiryService.Result.SKIPPED_NOTHING_HELD);
    }

    @Test
    void R03_21_startingAPaymentExactlyAtExpiryIs409() throws Exception {
        UUID type = openType(1_000, 5, 1);
        String owner = email("late");
        UUID res = hold(owner, type, 1);
        CLOCK.now = expiresAt(res);
        MvcResult r = mvc.perform(post("/api/payment/requests").with(buyer(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reservationId\":\"" + res + "\",\"forceOutcome\":\"COMPLETED\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(db.queryForObject("SELECT count(*) FROM payment_requests WHERE reservation_id=?", Long.class, res)).isZero();
    }

    @Test
    void R03_22_theExpirySelectionIsServedByTheDedicatedPartialIndexes() {
        assertThat(db.queryForList("SELECT indexname FROM pg_indexes WHERE indexname IN ('idx_tickets_reserved_expiry','idx_tickets_reserved_owner','idx_tickets_reserved_id')", String.class))
                .containsExactlyInAnyOrder("idx_tickets_reserved_expiry", "idx_tickets_reserved_owner", "idx_tickets_reserved_id");
        List<String> plan = db.execute((org.springframework.jdbc.core.ConnectionCallback<List<String>>) c -> {
            try (var st = c.createStatement()) {
                st.execute("SET enable_seqscan = off");
                var rs = st.executeQuery("EXPLAIN SELECT id FROM tickets WHERE status='RESERVED' AND reservation_expires_at <= now()");
                java.util.ArrayList<String> out = new java.util.ArrayList<>();
                while (rs.next()) out.add(rs.getString(1));
                st.execute("RESET enable_seqscan");
                return out;
            }
        });
        assertThat(String.join("\n", plan)).as("partial RESERVED index, not a sequential scan").contains("idx_tickets_reserved").doesNotContain("Seq Scan");
    }

    // ================================================================================== R04 — account cap

    @Test
    void R04_02_aBundleThatFitsExactlyUnderTheCapIsAccepted() throws Exception {
        String owner = email("n");
        assertThat(reserveStatus(buyer(owner), openType(1_000, 50, 1), 8)).isEqualTo(201);
        assertThat(reserveStatus(buyer(owner), openType(1_000, 50, 2), 1)).as("8 + 2 physical tickets = 10").isEqualTo(201);
    }

    @Test
    void R04_04_aBundleThatWouldCrossTheCapIs429AndChangesNothing() throws Exception {
        String owner = email("n");
        assertThat(reserveStatus(buyer(owner), openType(1_000, 50, 1), 9)).isEqualTo(201);
        UUID bundle = openType(1_000, 50, 2);
        assertThat(reserveStatus(buyer(owner), bundle, 1)).isEqualTo(429);
        assertUntouched(bundle);
    }

    @Test
    void R04_05_aHoldWithAPendingPaymentStillCountsTowardsTheCap() throws Exception {
        String owner = email("n");
        UUID type = openType(1_000, 50, 1);
        UUID res = hold(owner, type, 10);
        payment(res, PaymentStatus.PENDING);
        assertThat(reserveStatus(buyer(owner), type, 1)).isEqualTo(429);
    }

    @Test
    void R04_06_aWaitlistOfferHoldCountsTowardsTheCap() throws Exception {
        UUID type = openType(1_000, 10, 1);
        String owner = email("w"), blockerOwner = email("blk");
        UUID blocker = hold(blockerOwner, type, 10);                    // sold out
        assertThat(joinWaitlist(owner, type, 9).getResponse().getStatus()).isEqualTo(201);
        assertThat(cancelStatus(buyer(blockerOwner), blocker)).isEqualTo(204);
        UUID entry = db.queryForObject("SELECT entry_id FROM waitlist_entries WHERE ticket_type_id=? AND lower(owner_email)=lower(?)", UUID.class, type, owner);
        assertThat(promotion.promote(entry)).isTrue();
        assertThat(heldBy(owner)).isEqualTo(9);
        assertThat(reserveStatus(buyer(owner), type, 2)).as("9 offered + 2 > 10").isEqualTo(429);
        assertThat(reserveStatus(buyer(owner), type, 1)).isEqualTo(201);
    }

    @Test
    void R04_07_issuedTicketsDoNotCountTowardsTheHeldTicketCap() throws Exception {
        String owner = email("n");
        UUID type = openType(1_000, 50, 1);
        UUID res = hold(owner, type, 10);
        db.update("UPDATE tickets SET status='ISSUED' WHERE reservation_id=?", res);
        db.update("UPDATE ticket_types SET issued_count = issued_count + 10, reserved_count = reserved_count - 10 WHERE ticket_type_id=?", type);
        assertThat(reserveStatus(buyer(owner), type, 5)).as("there is no cumulative purchase limit").isEqualTo(201);
    }

    @Test
    void R04_09_aCancelledHoldReopensTheCap() throws Exception {
        String owner = email("n");
        UUID type = openType(1_000, 50, 1);
        UUID res = hold(owner, type, 10);
        assertThat(reserveStatus(buyer(owner), type, 1)).isEqualTo(429);
        assertThat(cancelStatus(buyer(owner), res)).isEqualTo(204);
        assertThat(reserveStatus(buyer(owner), type, 10)).isEqualTo(201);
    }

    // ================================================================================== R05 — buyer cancel

    @Test
    void R05_03_aSuccessfulCancelIs204WithNoBody() throws Exception {
        String owner = email("o");
        UUID res = hold(owner, openType(1_000, 5, 1), 1);
        MvcResult r = mvc.perform(post("/api/reservations/" + res + "/cancel").with(buyer(owner))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(204);
        assertThat(r.getResponse().getContentAsString()).isEmpty();
    }

    @Test
    void R05_06_anAlreadyIssuedReservationCannotBeCancelled() throws Exception {
        String owner = email("o");
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(owner, type, 1);
        db.update("UPDATE tickets SET status='ISSUED' WHERE reservation_id=?", res);
        db.update("UPDATE ticket_types SET issued_count = issued_count + 1, reserved_count = reserved_count - 1 WHERE ticket_type_id=?", type);
        assertThat(cancelStatus(buyer(owner), res)).isEqualTo(409);
        assertThat(ticketsIn(res, "ISSUED")).isEqualTo(1);
    }

    @Test
    void R05_07_someoneElsesReservationLooksExactlyLikeAMissingOne() throws Exception {
        String owner = email("o");
        UUID res = hold(owner, openType(1_000, 5, 1), 1);
        MvcResult other = mvc.perform(post("/api/reservations/" + res + "/cancel").with(buyer(email("x")))).andReturn();
        MvcResult missing = mvc.perform(post("/api/reservations/" + UUID.randomUUID() + "/cancel").with(buyer(email("x")))).andReturn();
        assertThat(other.getResponse().getStatus()).isEqualTo(404);
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(other).get("message").asText().replaceAll("[0-9a-f-]{36}", "ID")).isEqualTo(body(missing).get("message").asText().replaceAll("[0-9a-f-]{36}", "ID"));
        assertThat(ticketsIn(res, "RESERVED")).isEqualTo(1);
    }

    @Test
    void R05_08_aNonexistentReservationIs404() throws Exception {
        assertThat(cancelStatus(buyer(email("x")), UUID.randomUUID())).isEqualTo(404);
    }

    @Test
    void R05_10_aFailedPaymentDoesNotBlockTheBuyerCancel() throws Exception {
        String owner = email("o");
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(owner, type, 1);
        payment(res, PaymentStatus.FAILED);
        assertThat(cancelStatus(buyer(owner), res)).isEqualTo(204);
        assertThat(reservedCount(type)).isZero();
    }

    @Test
    void R05_11_refundRequiredDoesNotBlockTheCancelAndTheObligationRemains() throws Exception {
        // D-15' delta against the original design cell (409): the unfulfilled hold is releasable; the payment obligation stays.
        String owner = email("o");
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(owner, type, 1);
        payment(res, PaymentStatus.REFUND_REQUIRED);
        assertThat(cancelStatus(buyer(owner), res)).isEqualTo(204);
        assertThat(reservedCount(type)).isZero();
        assertThat(db.queryForObject("SELECT status FROM payment_requests WHERE reservation_id=?", String.class, res)).isEqualTo("REFUND_REQUIRED");
    }

    @Test
    void R05_19_anUnverifiedOwnerIsStillRefusedANewReservation() throws Exception {
        String owner = email("unv"); unverified(owner);
        UUID type = openType(1_000, 5, 1);
        assertThat(reserveStatus(buyer(owner), type, 1)).isEqualTo(403);
    }

    @Test
    void R05_20_whenIdentityIsDownCancelIs503AndChangesNothing() throws Exception {
        String owner = email("o");
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(owner, type, 1);
        when(authority.resolve(any())).thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(cancelStatus(buyer(owner), res)).isEqualTo(503);
        assertThat(ticketsIn(res, "RESERVED")).isEqualTo(1);
    }

    @Test
    void R05_21_cancelWithoutATokenIs401() throws Exception {
        assertThat(mvc.perform(post("/api/reservations/" + UUID.randomUUID() + "/cancel")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void R05_22_threeSequentialCancelsReleaseQuotaAndCouponOnce() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_000, 5, 1);
        coupon(event, "TRIPLE", "FIXED", 100, 5);
        String owner = email("o");
        MvcResult r = reserve(buyer(owner), type, 1, "TRIPLE");
        UUID res = reservationOf(r);
        for (int i = 0; i < 3; i++) assertThat(cancelStatus(buyer(owner), res)).isEqualTo(204);
        assertThat(reservedCount(type)).isZero();
        assertThat(redeemed("TRIPLE", event)).isZero();
    }

    @Test
    void R05_23_cancellingAfterTheSystemAlreadyExpiredTheHoldIsASafeNoOp() throws Exception {
        String owner = email("o");
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(owner, type, 1);
        CLOCK.now = expiresAt(res).plusSeconds(1);
        assertThat(expiry.releaseIfEligible(res)).isEqualTo(ReservationExpiryService.Result.RELEASED);
        assertThat(cancelStatus(buyer(owner), res)).isEqualTo(204);
        assertThat(reservedCount(type)).isZero();
    }

    @Test
    void R05_24_cancellingAWaitlistOfferReleasesItAndTheSweepClosesTheEntry() throws Exception {
        UUID type = openType(1_000, 2, 1);
        String blockerOwner = email("blk"), queued = email("q");
        UUID blocker = hold(blockerOwner, type, 2);
        assertThat(joinWaitlist(queued, type, 2).getResponse().getStatus()).isEqualTo(201);
        assertThat(cancelStatus(buyer(blockerOwner), blocker)).isEqualTo(204);
        UUID entry = db.queryForObject("SELECT entry_id FROM waitlist_entries WHERE ticket_type_id=? AND lower(owner_email)=lower(?)", UUID.class, type, queued);
        assertThat(promotion.promote(entry)).isTrue();
        UUID offer = db.queryForObject("SELECT reservation_id FROM waitlist_entries WHERE entry_id=?", UUID.class, entry);
        assertThat(cancelStatus(buyer(queued), offer)).isEqualTo(204);
        assertThat(promotion.settleOffers()).isGreaterThanOrEqualTo(1);
        assertThat(db.queryForObject("SELECT status FROM waitlist_entries WHERE entry_id=?", String.class, entry)).isEqualTo("EXPIRED");
        assertThat(reservedCount(type)).isZero();
    }

    // ================================================================================== DET — reservation detail

    @Test
    void DET_01_detailHasTheDocumentedSchema() throws Exception {
        String owner = email("d");
        JsonNode d = detail(owner, hold(owner, openType(1_000, 5, 1), 1));
        assertThat(d.fieldNames()).toIterable().contains("reservationId", "eventId", "ticketTypeId", "status", "physicalTicketCount",
                "totalCents", "expiresAt", "serverTime", "paymentStatus", "canCancel", "canPay");
    }

    @Test
    void DET_02_everyDerivedStateIsReportedCorrectly() throws Exception {
        String o = email("s");
        UUID type = openType(1_000, 20, 1);
        UUID held = hold(o, type, 1);
        assertThat(detail(o, held).get("status").asText()).isEqualTo("HELD");

        UUID pend = hold(o, type, 1); payment(pend, PaymentStatus.PENDING);
        assertThat(detail(o, pend).get("status").asText()).isEqualTo("PAYMENT_PENDING");

        UUID paid = hold(o, type, 1); payment(paid, PaymentStatus.COMPLETED);
        assertThat(detail(o, paid).get("status").asText()).isEqualTo("AWAITING_ISSUANCE");

        UUID refund = hold(o, type, 1); payment(refund, PaymentStatus.REFUND_REQUIRED);
        assertThat(detail(o, refund).get("status").asText()).isEqualTo("REFUND_REQUIRED_UNRELEASED");

        UUID cancelled = hold(o, type, 1); assertThat(cancelStatus(buyer(o), cancelled)).isEqualTo(204);
        assertThat(detail(o, cancelled).get("status").asText()).isEqualTo("CANCELLED");

        UUID issued = hold(o, type, 1);
        db.update("UPDATE tickets SET status='ISSUED' WHERE reservation_id=?", issued);
        db.update("UPDATE ticket_types SET issued_count = issued_count + 1, reserved_count = reserved_count - 1 WHERE ticket_type_id=?", type);
        assertThat(detail(o, issued).get("status").asText()).isEqualTo("FULFILLED");

        UUID lapsed = hold(o, type, 1);
        CLOCK.now = expiresAt(lapsed).plusSeconds(5);
        assertThat(detail(o, lapsed).get("status").asText()).isEqualTo("EXPIRED_UNRELEASED");
    }

    @Test
    void DET_03_totalCentsSumsEveryTicketOfTheReservationEvenCancelledOnes() throws Exception {
        String o = email("t");
        UUID res = hold(o, openType(10_001, 5, 2), 1);
        assertThat(cancelStatus(buyer(o), res)).isEqualTo(204);
        assertThat(detail(o, res).get("totalCents").asLong()).isEqualTo(10_001);
    }

    @Test
    void DET_04_detailReportsAParseableServerTimeAndIsNotCacheable() throws Exception {
        String o = email("c");
        UUID res = hold(o, openType(1_000, 5, 1), 1);
        MvcResult r = mvc.perform(get("/api/reservations/" + res).with(buyer(o))).andReturn();
        assertThat(Instant.parse(body(r).get("serverTime").asText())).isNotNull();
        assertThat(String.valueOf(r.getResponse().getHeader("Cache-Control"))).contains("no-store");
    }

    @Test
    void DET_06_expiresAtRemainsAfterCancellation() throws Exception {
        String o = email("e");
        UUID res = hold(o, openType(1_000, 5, 1), 1);
        assertThat(cancelStatus(buyer(o), res)).isEqualTo(204);
        assertThat(detail(o, res).get("expiresAt").isNull()).isFalse();
    }

    @Test
    void DET_08_detailExposesNeitherGrossNorDiscountFields() throws Exception {
        String o = email("e");
        JsonNode d = detail(o, hold(o, openType(1_000, 5, 1), 1));
        assertThat(d.has("discountCents")).isFalse();
        assertThat(d.has("grossCents")).isFalse();
    }

    @Test
    void DET_09_aMalformedReservationIdIs400() throws Exception {
        assertThat(mvc.perform(get("/api/reservations/not-a-uuid").with(buyer(email("x")))).andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void DET_11_aMissingIdAndSomeoneElsesIdGiveTheSame404Body() throws Exception {
        String o = email("o");
        UUID res = hold(o, openType(1_000, 5, 1), 1);
        MvcResult other = mvc.perform(get("/api/reservations/" + res).with(buyer(email("x")))).andReturn();
        MvcResult missing = mvc.perform(get("/api/reservations/" + UUID.randomUUID()).with(buyer(email("x")))).andReturn();
        assertThat(other.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(other).get("message").asText().replaceAll("[0-9a-f-]{36}", "ID")).isEqualTo(body(missing).get("message").asText().replaceAll("[0-9a-f-]{36}", "ID"));
    }

    // ================================================================================== QTE — quote

    private JsonNode quote(UUID type, int qty, String coupon, int expected, boolean anonymous) throws Exception {
        var req = get("/api/ticket-types/" + type + "/quote").param("quantity", String.valueOf(qty));
        if (coupon != null) req.param("coupon", coupon);
        if (!anonymous) req.with(buyer(email("q")));
        MvcResult r = mvc.perform(req).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(expected);
        return expected == 200 ? body(r) : null;
    }

    @Test
    void QTE_01_aBundleQuoteHasEveryDocumentedField() throws Exception {
        UUID type = openType(10_001, 10, 2);
        JsonNode q = quote(type, 2, null, 200, true);
        assertThat(q.get("ticketCount").asInt()).isEqualTo(4);
        assertThat(q.get("grossCents").asLong()).isEqualTo(20_002);
        assertThat(q.get("discountCents").asLong()).isZero();
        assertThat(q.get("totalCents").asLong()).isEqualTo(20_002);
        assertThat(q.get("unitPriceCents").asLong()).isEqualTo(10_001);
    }

    @Test
    void QTE_02_QTE_05_aQuoteChangesNoCounterCouponOrOutbox() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_000, 10, 1);
        coupon(event, "QCP", "PERCENT", 10, 3);
        long outbox = outboxRows();
        quote(type, 3, "QCP", 200, true);
        assertUntouched(type);
        assertThat(redeemed("QCP", event)).isZero();
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    @Test
    void QTE_03_percentAndFixedCouponsQuoteTheDocumentedAmounts() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_001, 10, 1);
        coupon(event, "PCT", "PERCENT", 10, 5);
        coupon(event, "FIX", "FIXED", 500, 5);
        JsonNode pct = quote(type, 2, "PCT", 200, true);
        assertThat(pct.get("discountCents").asLong()).as("floor(10% of 10001)=1000 per unit x2").isEqualTo(2_000);
        assertThat(pct.get("totalCents").asLong()).isEqualTo(18_002);
        JsonNode fix = quote(type, 2, "FIX", 200, true);
        assertThat(fix.get("discountCents").asLong()).isEqualTo(1_000);
        assertThat(fix.get("totalCents").asLong()).isEqualTo(19_002);
    }

    @Test
    void QTE_04_quoteAndReserveAgreeOnTotalsForManyInputs() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_001, 400, 1);
        coupon(event, "AGREE", "PERCENT", 15, 500);
        coupon(event, "AGREEF", "FIXED", 777, 500);
        String[] codes = {null, "AGREE", "AGREEF"};
        for (int qty = 1; qty <= 10; qty++) {
            for (String code : codes) {
                JsonNode q = quote(type, qty, code, 200, true);
                MvcResult r = reserve(buyer(email("agree")), type, qty, code);
                assertThat(r.getResponse().getStatus()).isEqualTo(201);
                assertThat(body(r).get("totalCents").asLong()).as("qty=%d code=%s".formatted(qty, code)).isEqualTo(q.get("totalCents").asLong());
                assertThat(body(r).get("discountCents").asLong()).isEqualTo(q.get("discountCents").asLong());
            }
        }
    }

    @Test
    void QTE_06_QTE_07_QTE_08_badQuantitiesAre400() throws Exception {
        UUID type = openType(1_000, 20, 1);
        quote(type, 0, null, 400, true);
        quote(type, 11, null, 400, true);
        assertThat(mvc.perform(get("/api/ticket-types/" + type + "/quote")).andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(get("/api/ticket-types/" + type + "/quote").param("quantity", "x")).andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void QTE_10_QTE_11_unknownAndWrongTypeCouponsAre400() throws Exception {
        UUID event = publishedEvent();
        UUID t1 = type(event, 1_000, 5, 1), t2 = type(event, 1_000, 5, 1);
        coupon(event, "ONLYT2Q", "FIXED", 100, 5, t2);
        quote(t1, 1, "NOSUCH", 400, true);
        quote(t1, 1, "ONLYT2Q", 400, true);
        quote(t2, 1, "ONLYT2Q", 200, true);
    }

    @Test
    void QTE_12_QTE_15_afterAPriceChangeReserveChargesTheNewPriceAndItsTotalIsAuthoritative() throws Exception {
        UUID type = openType(10_000, 5, 1);
        long quoted = quote(type, 1, null, 200, true).get("totalCents").asLong();
        db.update("UPDATE ticket_types SET price_cents = 13_000 WHERE ticket_type_id=?", type);
        MvcResult r = reserve(buyer(email("p")), type, 1, null);
        assertThat(quoted).isEqualTo(10_000);
        assertThat(body(r).get("totalCents").asLong()).isEqualTo(13_000);
    }

    @Test
    void QTE_13_aChangedCouponPolicyAppliesAtReserveTime() throws Exception {
        UUID event = publishedEvent();
        UUID type = type(event, 10_000, 5, 1);
        coupon(event, "CHG", "FIXED", 1_000, 5);
        assertThat(quote(type, 1, "CHG", 200, true).get("totalCents").asLong()).isEqualTo(9_000);
        db.update("UPDATE coupons SET discount_value = 4_000 WHERE event_id=? AND code='CHG'", event);
        assertThat(body(reserve(buyer(email("c")), type, 1, "CHG")).get("totalCents").asLong()).isEqualTo(6_000);
    }

    @Test
    void QTE_16_QTE_17_QTE_18_QTE_20_hiddenOrUnavailableResourcesAreAnonymous404() throws Exception {
        UUID draftEvent = publishedEvent(); UUID draftType = type(draftEvent, 1_000, 5, 1);
        db.update("UPDATE events SET status='DRAFT' WHERE event_id=?", draftEvent);
        quote(draftType, 1, null, 404, true);                                  // QTE-16
        UUID cancelledEvent = publishedEvent(); UUID cancelledType = type(cancelledEvent, 1_000, 5, 1);
        db.update("UPDATE events SET status='CANCELLED' WHERE event_id=?", cancelledEvent);
        quote(cancelledType, 1, null, 404, true);                              // QTE-17
        UUID pastEvent = publishedEvent(); UUID pastType = type(pastEvent, 1_000, 5, 1);
        db.update("UPDATE events SET starts_at = now() - interval '3 day', ends_at = now() - interval '2 day' WHERE event_id=?", pastEvent);
        quote(pastType, 1, null, 404, true);                                   // QTE-18
        quote(UUID.randomUUID(), 1, null, 404, true);                          // QTE-20
        // the 404 bodies must not distinguish hidden from missing
        MvcResult hidden = mvc.perform(get("/api/ticket-types/" + draftType + "/quote").param("quantity", "1")).andReturn();
        MvcResult missing = mvc.perform(get("/api/ticket-types/" + UUID.randomUUID() + "/quote").param("quantity", "1")).andReturn();
        assertThat(body(hidden).get("message").asText().replaceAll("[0-9a-f-]{36}", "ID")).isEqualTo(body(missing).get("message").asText().replaceAll("[0-9a-f-]{36}", "ID"));
    }

    @Test
    void QTE_19_aPublishedEventsQuoteIsPublicEvenWhenIdentityIsDown() throws Exception {
        UUID type = openType(1_000, 5, 1);
        when(authority.resolve(any())).thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE));
        quote(type, 1, null, 200, true);
    }

    // ================================================================================== AUT — authorization

    @Test
    void AUT_04_AUT_05_aLockedAccountCannotReadOrCancel() throws Exception {
        String o = email("o");
        UUID res = hold(o, openType(1_000, 5, 1), 1);
        AUTHORITY.put(o, new CurrentAuthority("LOCKED", List.of("USER"), true));
        assertThat(mvc.perform(get("/api/reservations/" + res).with(buyer(o))).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(cancelStatus(buyer(o), res)).isEqualTo(403);
        assertThat(ticketsIn(res, "RESERVED")).isEqualTo(1);
    }

    @Test
    void AUT_06_AUT_07_AUT_08_anUnverifiedOwnerReadsAnotherUserAndAdminGet404() throws Exception {
        String o = email("o");
        UUID res = hold(o, openType(1_000, 5, 1), 1);
        unverified(o);
        assertThat(mvc.perform(get("/api/reservations/" + res).with(buyer(o))).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get("/api/reservations/" + res).with(buyer(email("x")))).andReturn().getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/api/reservations/" + res).with(as(ORG, "ADMIN"))).andReturn().getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void AUT_09_detailIs503WhenIdentityIsDown() throws Exception {
        String o = email("o");
        UUID res = hold(o, openType(1_000, 5, 1), 1);
        when(authority.resolve(any())).thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(mvc.perform(get("/api/reservations/" + res).with(buyer(o))).andReturn().getResponse().getStatus()).isEqualTo(503);
    }

    @Test
    void AUT_11_anUnverifiedBuyerCannotStartANewPaymentButKeepsAccessToAnExistingOne() throws Exception {
        String o = email("o");
        UUID type = openType(1_000, 5, 1);
        UUID existing = hold(o, type, 1);
        MvcResult first = mvc.perform(post("/api/payment/requests").with(buyer(o)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reservationId\":\"" + existing + "\",\"forceOutcome\":\"FAILED\"}")).andReturn();
        assertThat(first.getResponse().getStatus()).isIn(200, 201);
        UUID fresh = hold(o, type, 1);
        unverified(o);
        MvcResult newPay = mvc.perform(post("/api/payment/requests").with(buyer(o)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reservationId\":\"" + fresh + "\",\"forceOutcome\":\"COMPLETED\"}")).andReturn();
        assertThat(newPay.getResponse().getStatus()).isEqualTo(403);
        MvcResult replay = mvc.perform(post("/api/payment/requests").with(buyer(o)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reservationId\":\"" + existing + "\",\"forceOutcome\":\"FAILED\"}")).andReturn();
        assertThat(replay.getResponse().getStatus()).as("existing obligation stays reachable").isIn(200, 201);
    }
}
