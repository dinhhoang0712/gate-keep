package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ticketing.catalog.application.port.CancelOutcome;
import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.ConfirmReservationCommand;
import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.ManageCouponsUseCase;
import com.ticketing.catalog.application.port.RefundReservationUseCase;
import com.ticketing.catalog.application.port.ReservationResult;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.WaitlistUseCase;
import com.ticketing.catalog.application.service.ReservationExpiryService;
import com.ticketing.catalog.application.service.WaitlistPromotionService;
import com.ticketing.catalog.domain.model.CouponType;
import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import com.ticketing.support.AdmissionITSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BATCH-09 targeted lifecycle evidence on a real PostgreSQL 16 (Testcontainers): coupon redemption lifecycle (expiry, payment failure,
 * cancel, refund-after-issuance), bundle inventory + price consistency, waitlist atomicity / replay, and audit traceability of a coupon.
 * Payment failure is exercised as the cancel path the payment listener takes ("payment failed: ..."); the refund test needs the test-only MOCK completion hook.
 */
@org.springframework.test.context.TestPropertySource(properties = "ticketing.payment.allow-force-outcome=true") // test-only MOCK completion hook, same as Wp1205AuditIT; never set in any runtime config
class Batch09CouponBundleWaitlistIT extends AdmissionITSupport {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired ReserveTicketUseCase reserve;
    @Autowired CancelReservationUseCase cancelReservation;
    @Autowired ConfirmReservationUseCase confirm;
    @Autowired CreatePaymentRequestUseCase pay;
    @Autowired RefundReservationUseCase refund;
    @Autowired ReservationExpiryService expiry;
    @Autowired ManageCouponsUseCase coupons;
    @Autowired WaitlistUseCase waitlist;
    @Autowired WaitlistPromotionService promotion;
    @Autowired PlatformTransactionManager tm;

    private com.ticketing.catalog.domain.model.TicketType type(UUID eventId, long price, int quota, int bundle) {
        return createTicketType.createTicketType(new CreateTicketTypeCommand(eventId, "B09-" + UUID.randomUUID(), price, quota,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, bundle));
    }

    private ReservationResult reserveWith(String owner, UUID typeId, int qty, String code) {
        return reserve.reserveTickets(new ReserveTicketCommand(owner, typeId, qty, "Holder", owner, code, false));
    }

    private int redeemed(UUID couponId) {
        return jdbc.queryForObject("SELECT redeemed_count FROM coupons WHERE coupon_id = ?", Integer.class, couponId);
    }

    private int reservedCount(UUID typeId) {
        return jdbc.queryForObject("SELECT reserved_count FROM ticket_types WHERE ticket_type_id = ?", Integer.class, typeId);
    }

    private List<JsonNode> audit(String action, Object resourceId) {
        return jdbc.queryForList("SELECT envelope::text FROM audit_source_event WHERE envelope->>'action' = ? AND envelope->'resource'->>'id' = ? ORDER BY source_seq",
                String.class, action, String.valueOf(resourceId)).stream().map(s -> {
            try {
                return JSON.readTree(s);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).toList();
    }

    private void lapse(UUID reservationId) {
        jdbc.update("UPDATE tickets SET reservation_expires_at = now() - interval '1 minute' WHERE reservation_id = ?", reservationId);
    }

    @Test
    void couponRedemptionIsReturnedExactlyOnceWhenTheHoldExpiresAndAReplayChangesNothing() throws Exception {
        UUID eventId = newEvent();
        var t = type(eventId, 10_000, 20, 1);
        var c = coupons.createCoupon(new ManageCouponsUseCase.CreateCouponCommand(eventId, "EXP-" + UUID.randomUUID().toString().substring(0, 6), CouponType.PERCENT, 10, null, 1, null, null, ORG));
        ReservationResult r = reserveWith("b09-exp@example.com", t.getTicketTypeId(), 1, c.getCode());
        assertThat(redeemed(c.getCouponId())).isEqualTo(1);
        assertThat(r.totalCents()).isEqualTo(9_000);

        lapse(r.reservationId());
        assertThat(expiry.releaseIfEligible(r.reservationId())).isEqualTo(ReservationExpiryService.Result.RELEASED);
        assertThat(expiry.releaseIfEligible(r.reservationId())).isEqualTo(ReservationExpiryService.Result.SKIPPED_NOTHING_HELD); // replay
        assertThat(redeemed(c.getCouponId())).isZero();
        assertThat(reservedCount(t.getTicketTypeId())).isZero();
        assertThat(audit("RESERVATION_EXPIRED_OR_CANCELLED", r.reservationId())).hasSize(1);
        // the freed single redemption can be used again
        assertThat(reserveWith("b09-exp2@example.com", t.getTicketTypeId(), 1, c.getCode()).totalCents()).isEqualTo(9_000);
        assertThat(redeemed(c.getCouponId())).isEqualTo(1);
    }

    @Test
    void aFailedPaymentReleasesTheCouponOnceAndRetriesAreNoOps() {
        UUID eventId = newEvent();
        var t = type(eventId, 5_000, 20, 1);
        var c = coupons.createCoupon(new ManageCouponsUseCase.CreateCouponCommand(eventId, "PF-" + UUID.randomUUID().toString().substring(0, 6), CouponType.FIXED, 500, null, 3, null, null, ORG));
        ReservationResult r = reserveWith("b09-pf@example.com", t.getTicketTypeId(), 1, c.getCode());
        assertThat(redeemed(c.getCouponId())).isEqualTo(1);
        assertThat(cancelReservation.cancelReservation(new CancelReservationCommand(r.reservationId(), "payment failed: declined"))).isEqualTo(CancelOutcome.CANCELLED);
        assertThat(cancelReservation.cancelReservation(new CancelReservationCommand(r.reservationId(), "payment failed: declined"))).isEqualTo(CancelOutcome.NOTHING_TO_RELEASE);
        assertThat(redeemed(c.getCouponId())).isZero();
        assertThat(audit("RESERVATION_EXPIRED_OR_CANCELLED", r.reservationId())).hasSize(1)
                .allMatch(e -> e.get("reasonCode").asText().equals("PAYMENT_FAILED"));
    }

    @Test
    void aRefundAfterIssuanceDoesNotRestoreTheRedemptionAndReplayedConfirmationIssuesNothingMore() throws Exception {
        UUID eventId = newEvent();
        var t = type(eventId, 8_000, 20, 1);
        var c = coupons.createCoupon(new ManageCouponsUseCase.CreateCouponCommand(eventId, "RF-" + UUID.randomUUID().toString().substring(0, 6), CouponType.PERCENT, 25, null, 2, null, null, ORG));
        ReservationResult r = reserveWith("b09-rf@example.com", t.getTicketTypeId(), 1, c.getCode());
        pay.createPaymentRequest(new CreatePaymentRequestCommand("b09-rf@example.com", r.reservationId(), "COMPLETED"));
        confirm.confirmReservation(new ConfirmReservationCommand(r.reservationId()));
        confirm.confirmReservation(new ConfirmReservationCommand(r.reservationId())); // redelivery of the payment event
        assertThat(count("SELECT count(*) FROM tickets WHERE reservation_id = ? AND status = 'ISSUED'", r.reservationId())).isEqualTo(1);
        assertThat(redeemed(c.getCouponId())).isEqualTo(1);

        java.util.concurrent.CompletableFuture.runAsync(() -> refund.refundReservation(r.reservationId())).get();
        assertThat(count("SELECT count(*) FROM tickets WHERE reservation_id = ? AND status = 'REFUNDED'", r.reservationId())).isEqualTo(1);
        assertThat(redeemed(c.getCouponId())).as("AC-CPN-03-05: no restore after issuance").isEqualTo(1);
        assertThat(cancelReservation.cancelReservation(new CancelReservationCommand(r.reservationId(), "refunded"))).isEqualTo(CancelOutcome.NOTHING_TO_RELEASE);
        assertThat(redeemed(c.getCouponId())).isEqualTo(1);
    }

    @Test
    void aBundleHoldsAllItsTicketsOrNoneAndItsPricesAddUpToTheTotalWithAndWithoutACoupon() {
        UUID eventId = newEvent();
        var t = type(eventId, 10_001, 8, 4); // bundle of 4, 8 tickets = 2 units
        String owner = "b09-bundle@example.com";
        ReservationResult one = reserveWith(owner, t.getTicketTypeId(), 1, null);
        assertThat(one.tickets()).hasSize(4);
        assertThat(one.tickets().stream().mapToLong(x -> x.getPriceCents()).sum()).isEqualTo(10_001).isEqualTo(one.totalCents());
        assertThat(one.tickets().stream().map(x -> x.getPriceCents()).toList()).containsExactly(2501L, 2500L, 2500L, 2500L);
        assertThat(reservedCount(t.getTicketTypeId())).isEqualTo(4);

        // 3 units would need 12 tickets: refused whole, nothing partially held
        assertThatThrownBy(() -> reserveWith("b09-bundle2@example.com", t.getTicketTypeId(), 3, null)).isInstanceOf(RuntimeException.class);
        assertThat(reservedCount(t.getTicketTypeId())).isEqualTo(4);

        var c = coupons.createCoupon(new ManageCouponsUseCase.CreateCouponCommand(eventId, "BD-" + UUID.randomUUID().toString().substring(0, 6), CouponType.PERCENT, 50, null, null, null, null, ORG));
        ReservationResult two = reserveWith("b09-bundle3@example.com", t.getTicketTypeId(), 1, c.getCode());
        assertThat(two.totalCents()).isEqualTo(5_001); // 10001 - floor(10001*50/100)=5000 -> 5001
        assertThat(two.tickets().stream().mapToLong(x -> x.getPriceCents()).sum()).isEqualTo(two.totalCents());
        assertThat(reservedCount(t.getTicketTypeId())).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT issued_count + reserved_count <= quota FROM ticket_types WHERE ticket_type_id = ?", Boolean.class, t.getTicketTypeId())).isTrue();

        cancelReservation.cancelReservation(new CancelReservationCommand(one.reservationId(), "cancelled by buyer"));
        cancelReservation.cancelReservation(new CancelReservationCommand(two.reservationId(), "cancelled by buyer"));
        assertThat(reservedCount(t.getTicketTypeId())).isZero();
        assertThat(redeemed(c.getCouponId())).isZero();
    }

    @Test
    void aPromotionThatDiesBeforeCommitLeavesTheEntryWaitingAndAReplayOffersExactlyOnce() {
        UUID eventId = newEvent();
        var t = type(eventId, 0, 1, 1);
        ReservationResult held = reserveWith("b09-wl-holder@example.com", t.getTicketTypeId(), 1, null);
        var entry = waitlist.join(new WaitlistUseCase.JoinWaitlistCommand("b09-wl@example.com", t.getTicketTypeId(), 1, "W", "b09-wl@example.com"));
        cancelReservation.cancelReservation(new CancelReservationCommand(held.reservationId(), "released"));

        // "service restart in the middle of an allocation" == the transaction never commits
        assertThatThrownBy(() -> new TransactionTemplate(tm).executeWithoutResult(s -> {
            assertThat(promotion.promote(entry.getEntryId())).isTrue();
            throw new IllegalStateException("process killed before commit");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM waitlist_entries WHERE entry_id = ?", String.class, entry.getEntryId())).isEqualTo("WAITING");
        assertThat(reservedCount(t.getTicketTypeId())).isZero();
        assertThat(count("SELECT count(*) FROM tickets WHERE owner_email = 'b09-wl@example.com'")).isZero();
        assertThat(audit("WAITLIST_ENTRY_CHANGED", entry.getEntryId())).hasSize(1); // only the join survived

        // the restarted job retries; a redelivered/duplicate trigger is a no-op
        assertThat(promotion.promote(entry.getEntryId())).isTrue();
        assertThat(promotion.promote(entry.getEntryId())).isFalse();
        assertThat(promotion.settleOffers()).isZero(); // still held, not yet paid
        assertThat(promotion.settleOffers()).isZero();
        assertThat(reservedCount(t.getTicketTypeId())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM tickets WHERE owner_email = 'b09-wl@example.com' AND status = 'RESERVED'")).isEqualTo(1);
        assertThat(audit("WAITLIST_ENTRY_CHANGED", entry.getEntryId())).hasSize(2);
        assertThat(count("SELECT count(*) FROM outbox_events WHERE topic = 'waitlist-offered' AND payload::text LIKE ?", "%" + entry.getEntryId() + "%")).isEqualTo(1);

        // the offer lapses: the sweep expires the entry once, and a second sweep is a no-op
        UUID offered = jdbc.queryForObject("SELECT reservation_id FROM waitlist_entries WHERE entry_id = ?", UUID.class, entry.getEntryId());
        lapse(offered);
        assertThat(expiry.releaseIfEligible(offered)).isEqualTo(ReservationExpiryService.Result.RELEASED);
        assertThat(promotion.settleOffers()).isEqualTo(1);
        assertThat(promotion.settleOffers()).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM waitlist_entries WHERE entry_id = ?", String.class, entry.getEntryId())).isEqualTo("EXPIRED");
        assertThat(reservedCount(t.getTicketTypeId())).isZero();
    }

    @Test
    void aCouponIsTraceableThroughItsOwnEventsWithoutEverStoringTheRawCode() throws Exception {
        UUID eventId = newEvent();
        var t = type(eventId, 3_000, 10, 1);
        String code = "SECRETCODE" + UUID.randomUUID().toString().substring(0, 4).toUpperCase();
        var c = coupons.createCoupon(new ManageCouponsUseCase.CreateCouponCommand(eventId, code, CouponType.FIXED, 1_000, null, 5, null, null, ORG));
        ReservationResult r = reserveWith("b09-trace@example.com", t.getTicketTypeId(), 1, code);
        cancelReservation.cancelReservation(new CancelReservationCommand(r.reservationId(), "cancelled by buyer"));

        JsonNode created = audit("RESERVATION_CREATED", r.reservationId()).get(0);
        JsonNode released = audit("RESERVATION_EXPIRED_OR_CANCELLED", r.reservationId()).get(0);
        assertThat(created.get("outcome").asText()).isEqualTo("SUCCESS");
        assertThat(created.get("scope").get("eventId").asText()).isEqualTo(eventId.toString());
        assertThat(created.get("after").get("coupon_applied").asBoolean()).isTrue();
        assertThat(created.get("after").get("discount_cents").asLong()).isEqualTo(1_000);
        assertThat(created.get("correlationId").asText()).isNotBlank();
        assertThat(released.get("reasonCode").asText()).isEqualTo("BUYER_CANCELLED");
        assertThat(released.get("before").get("status").asText()).isEqualTo("RESERVED");
        assertThat(released.get("after").get("status").asText()).isEqualTo("CANCELLED");
        assertThat(audit("COUPON_CREATED", c.getCouponId())).hasSize(1);
        // F-B09-04 (TL-approved): the coupon UUID (never the code) is in the metadata of both events, so the audit trail alone links reservation <-> coupon
        assertThat(created.get("metadata").get("coupon_id").asText()).isEqualTo(c.getCouponId().toString());
        assertThat(released.get("metadata").get("coupon_id").asText()).isEqualTo(c.getCouponId().toString());
        assertThat(jdbc.queryForObject("SELECT DISTINCT coupon_id FROM tickets WHERE reservation_id = ?", UUID.class, r.reservationId())).isEqualTo(c.getCouponId());
        // replay / duplicate: cancelling again records nothing more
        assertThat(cancelReservation.cancelReservation(new CancelReservationCommand(r.reservationId(), "cancelled by buyer"))).isEqualTo(CancelOutcome.NOTHING_TO_RELEASE);
        assertThat(audit("RESERVATION_EXPIRED_OR_CANCELLED", r.reservationId())).hasSize(1);
        assertThat(audit("RESERVATION_CREATED", r.reservationId())).hasSize(1);
        // a reservation WITHOUT a coupon keeps the previous shape: no coupon_id key at all (not null)
        ReservationResult plain = reserveWith("b09-trace2@example.com", t.getTicketTypeId(), 1, null);
        cancelReservation.cancelReservation(new CancelReservationCommand(plain.reservationId(), "cancelled by buyer"));
        assertThat(audit("RESERVATION_CREATED", plain.reservationId()).get(0).get("metadata").has("coupon_id")).isFalse();
        assertThat(audit("RESERVATION_CREATED", plain.reservationId()).get(0).get("after").get("coupon_applied").asBoolean()).isFalse();
        assertThat(audit("RESERVATION_EXPIRED_OR_CANCELLED", plain.reservationId()).get(0).get("metadata").has("coupon_id")).isFalse();
        // every stored envelope verifies against the shared contract (schema + allowlist + fingerprint), exactly what the central ingest checks
        var verifier = com.ticketing.audit.contract.EnvelopeVerifier.defaultVerifier(32768);
        for (String e : jdbc.queryForList("SELECT envelope::text FROM audit_source_event", String.class)) {
            verifier.verify(e);
        }
        // never the raw code, anywhere in the ledger
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_source_event WHERE envelope::text LIKE ?", Long.class, "%" + code + "%")).isZero();
    }
}
