package com.ticketing;

import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.BuyerCancelReservationUseCase;
import com.ticketing.catalog.application.port.GetReservationUseCase;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.service.ReservationExpiryService;
import com.ticketing.catalog.domain.exception.ReservationNotCancellableException;
import com.ticketing.catalog.domain.exception.ReservationNotFoundException;
import com.ticketing.catalog.domain.exception.TooManyActiveReservationsException;
import com.ticketing.catalog.infrastructure.persistence.ReservationLockAdapter;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BATCH-04 account cap, lock timeout, expiry and buyer cancel against real PostgreSQL 16 (Testcontainers).
 * Every scenario uses its own fresh event/accounts, so nothing here depends on or alters shared data.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, LifecycleIT.KafkaTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=false",
        "ticketing.reservation.max-active-per-email=10",
        "ticketing.payment.allow-force-outcome=true"
})
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class Batch04ReservationConcurrencyIT {

    private static final String ORG = "organizer@example.com";

    @Autowired CreateEventUseCase createEvent;
    @Autowired CreateTicketTypeUseCase createTicketType;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired CancelReservationUseCase cancel;
    @Autowired BuyerCancelReservationUseCase buyerCancel;
    @Autowired GetReservationUseCase getReservation;
    @Autowired ReservationExpiryService expiry;
    @Autowired PaymentRequestRepositoryPort payments;
    @Autowired com.ticketing.payment.application.port.CreatePaymentRequestUseCase pay;
    @Autowired ReservationLockAdapter lockAdapter;
    @Autowired JdbcTemplate jdbc;
    @Autowired javax.sql.DataSource dataSource;

    private UUID newPublishedEvent() {
        UUID eventId = createEvent.createEvent(new CreateEventCommand("B04 " + UUID.randomUUID(), "V",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31)), ORG, "d", null, null)).getEventId();
        jdbc.update("UPDATE events SET status='PUBLISHED' WHERE event_id=?", eventId);
        return eventId;
    }

    private UUID newType(UUID eventId, int quota, int bundle) {
        return createTicketType.createTicketType(new CreateTicketTypeCommand(eventId, "T-" + UUID.randomUUID(), 10_001, quota,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, bundle)).getTicketTypeId();
    }

    private UUID hold(String owner, UUID typeId, int quantity) {
        return reserve.reserveTickets(new ReserveTicketCommand(owner, typeId, quantity, "H", owner, null)).reservationId();
    }

    private long held(String owner) {
        return jdbc.queryForObject("SELECT count(*) FROM tickets WHERE lower(owner_email)=? AND status='RESERVED'", Long.class, owner);
    }

    private int reservedCount(UUID typeId) {
        return jdbc.queryForObject("SELECT reserved_count FROM ticket_types WHERE ticket_type_id=?", Integer.class, typeId);
    }

    private long heldTickets(UUID typeId) {
        return jdbc.queryForObject("SELECT count(*) FROM tickets WHERE ticket_type_id=? AND status='RESERVED'", Long.class, typeId);
    }

    private <T> List<Object> race(int threads, List<Callable<T>> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            var start = new java.util.concurrent.CountDownLatch(1);
            List<Future<Object>> futures = new ArrayList<>();
            for (var w : work) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        return w.call();
                    } catch (Throwable t) {
                        return t;
                    }
                }));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (var f : futures) results.add(f.get(60, TimeUnit.SECONDS));
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void sameAccountAcrossEventsAndTypesNeverExceedsTheCapUnderConcurrency() throws Exception {
        for (int round = 0; round < 5; round++) {
            String owner = "cap" + round + "-" + UUID.randomUUID() + "@example.com";
            UUID typeA = newType(newPublishedEvent(), 100, 1);
            UUID typeB = newType(newPublishedEvent(), 100, 1);
            List<Callable<UUID>> work = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                UUID type = i % 2 == 0 ? typeA : typeB;
                work.add(() -> hold(owner, type, 3)); // 12 requests x 3 tickets, cap 10 -> exactly 3 can succeed (9 tickets)
            }
            var results = race(12, work);
            long ok = results.stream().filter(r -> r instanceof UUID).count();
            long capped = results.stream().filter(r -> r instanceof TooManyActiveReservationsException).count();
            assertThat(results.stream().filter(r -> r instanceof Throwable && !(r instanceof TooManyActiveReservationsException)))
                    .as("no unexpected errors").isEmpty();
            assertThat(ok).isEqualTo(3);
            assertThat(capped).isEqualTo(9);
            assertThat(held(owner)).isEqualTo(9).isLessThanOrEqualTo(10);
            assertThat(reservedCount(typeA)).isEqualTo((int) heldTickets(typeA));
            assertThat(reservedCount(typeB)).isEqualTo((int) heldTickets(typeB));
        }
    }

    @Test
    void theCapCountsPhysicalTicketsNotBundlesOrReservations() throws Exception {
        String owner = "bundle-" + UUID.randomUUID() + "@example.com";
        UUID bundleOf4 = newType(newPublishedEvent(), 100, 4);
        hold(owner, bundleOf4, 2); // 8 physical tickets in one reservation
        assertThat(held(owner)).isEqualTo(8);
        assertThatThrownBy(() -> hold(owner, bundleOf4, 1)).isInstanceOf(TooManyActiveReservationsException.class); // 8 + 4 > 10
        assertThat(held(owner)).isEqualTo(8);
        UUID ordinary = newType(newPublishedEvent(), 100, 1);
        hold(owner, ordinary, 2); // 10 exactly is allowed
        assertThat(held(owner)).isEqualTo(10);
    }

    @Test
    void differentAccountsStayIndependentlyAdmissible() throws Exception {
        UUID type = newType(newPublishedEvent(), 1000, 1);
        List<Callable<UUID>> work = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String owner = "indep" + i + "-" + UUID.randomUUID() + "@example.com";
            work.add(() -> hold(owner, type, 10));
        }
        var results = race(10, work);
        assertThat(results).allMatch(r -> r instanceof UUID);
        assertThat(heldTickets(type)).isEqualTo(100);
        assertThat(reservedCount(type)).isEqualTo(100);
    }

    @Test
    void aRejectedReserveRollsBackCompletelyAndDoesNotConsumeTheCap() {
        String owner = "rb-" + UUID.randomUUID() + "@example.com";
        UUID tiny = newType(newPublishedEvent(), 1, 1);
        assertThatThrownBy(() -> hold(owner, tiny, 2)).isInstanceOf(com.ticketing.catalog.domain.exception.TicketTypeSoldOutException.class);
        assertThat(held(owner)).isZero();
        assertThat(reservedCount(tiny)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE ticket_type_id=?", Long.class, tiny)).isZero();
        UUID roomy = newType(newPublishedEvent(), 50, 1);
        hold(owner, roomy, 10); // the full cap is still available after the failed attempt
        assertThat(held(owner)).isEqualTo(10);
    }

    @Test
    void aBlockedAccountLockEndsInABoundedTemporaryFailureWithNothingChanged() throws Exception {
        String owner = "busy-" + UUID.randomUUID() + "@example.com";
        UUID type = newType(newPublishedEvent(), 10, 1);
        Object previous = ReflectionTestUtils.getField(lockAdapter, "lockTimeoutMs");
        ReflectionTestUtils.setField(lockAdapter, "lockTimeoutMs", 700L);
        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (var st = holder.createStatement()) {
                st.execute("SELECT pg_advisory_xact_lock(" + ReservationLockAdapter.ACCOUNT_NAMESPACE + ", "
                        + ReservationLockAdapter.accountKey(owner) + ")");
            }
            long t0 = System.nanoTime();
            assertThatThrownBy(() -> hold(owner, type, 1))
                    .isInstanceOfAny(org.springframework.dao.PessimisticLockingFailureException.class,
                            jakarta.persistence.PessimisticLockException.class, jakarta.persistence.LockTimeoutException.class);
            long millis = (System.nanoTime() - t0) / 1_000_000;
            assertThat(millis).isBetween(500L, 5_000L);
            holder.rollback();
        } finally {
            ReflectionTestUtils.setField(lockAdapter, "lockTimeoutMs", previous);
        }
        assertThat(held(owner)).isZero();
        assertThat(reservedCount(type)).isZero();
        hold(owner, type, 1); // the account is usable again once the lock is gone
    }

    @Test
    void expiryReleasesALapsedUnprotectedHoldExactlyOnceAndRestoresCounters() throws Exception {
        String owner = "exp-" + UUID.randomUUID() + "@example.com";
        UUID type = newType(newPublishedEvent(), 10, 1);
        UUID r = hold(owner, type, 3);
        assertThat(expiry.releaseIfEligible(r)).isEqualTo(ReservationExpiryService.Result.SKIPPED_NOT_ELIGIBLE); // still inside its TTL
        jdbc.update("UPDATE tickets SET reservation_expires_at = now() - interval '1 second' WHERE reservation_id=?", r);

        var results = race(6, java.util.Collections.nCopies(6, (Callable<Object>) () -> expiry.releaseIfEligible(r)));
        assertThat(results.stream().filter(x -> x == ReservationExpiryService.Result.RELEASED)).hasSize(1);
        assertThat(results).allMatch(x -> x instanceof ReservationExpiryService.Result);
        assertThat(reservedCount(type)).isZero();
        assertThat(held(owner)).isZero();
    }

    @Test
    void aPendingOrCompletedPaymentProtectsTheHoldFromExpiryAndBuyerCancel_RefundRequiredDoesNot() {
        String owner = "prot-" + UUID.randomUUID() + "@example.com";
        UUID type = newType(newPublishedEvent(), 20, 1);
        for (PaymentStatus status : new PaymentStatus[] {PaymentStatus.PENDING, PaymentStatus.COMPLETED}) {
            UUID r = hold(owner, type, 1);
            payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(r).amountCents(10_001)
                    .status(status).provider("MOCK").createdAt(Instant.now())
                    .completedAt(status == PaymentStatus.PENDING ? null : Instant.now()).build());
            jdbc.update("UPDATE tickets SET reservation_expires_at = now() - interval '1 minute' WHERE reservation_id=?", r);
            assertThat(expiry.releaseIfEligible(r)).isEqualTo(ReservationExpiryService.Result.SKIPPED_PROTECTED);
            assertThatThrownBy(() -> buyerCancel.cancel(r, owner)).isInstanceOf(ReservationNotCancellableException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id=? AND status='RESERVED'", Long.class, r)).isEqualTo(1);
        }
        UUID refundRequired = hold(owner, type, 1);
        payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(refundRequired).amountCents(10_001)
                .status(PaymentStatus.REFUND_REQUIRED).provider("MOCK").createdAt(Instant.now()).completedAt(Instant.now()).build());
        jdbc.update("UPDATE tickets SET reservation_expires_at = now() - interval '1 minute' WHERE reservation_id=?", refundRequired);
        assertThat(expiry.releaseIfEligible(refundRequired)).isEqualTo(ReservationExpiryService.Result.RELEASED);
        // the durable financial obligation is untouched
        assertThat(jdbc.queryForObject("SELECT status FROM payment_requests WHERE reservation_id=?", String.class, refundRequired)).isEqualTo("REFUND_REQUIRED");
        assertThat(expiry.releaseIfEligible(refundRequired)).isEqualTo(ReservationExpiryService.Result.SKIPPED_NOTHING_HELD);
    }

    @Test
    void holdsOfACancelledEventAreReleasedEvenBeforeTheirTtlButOnlyWhenUnprotected() {
        String owner = "evc-" + UUID.randomUUID() + "@example.com";
        UUID eventId = newPublishedEvent();
        UUID type = newType(eventId, 20, 1);
        UUID free = hold(owner, type, 1);
        UUID paying = hold(owner, type, 1);
        payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(paying).amountCents(10_001)
                .status(PaymentStatus.PENDING).provider("MOCK").createdAt(Instant.now()).build());
        jdbc.update("UPDATE events SET status='CANCELLED', cancelled_at=now(), cancel_reason='test', cancelled_by='a@x.com' WHERE event_id=?", eventId);

        var candidates = expiry.candidates(0, 500).stream().map(c -> c.reservationId()).toList();
        assertThat(candidates).contains(free).doesNotContain(paying);
        assertThat(expiry.releaseIfEligible(free)).isEqualTo(ReservationExpiryService.Result.RELEASED);
        assertThat(expiry.releaseIfEligible(paying)).isEqualTo(ReservationExpiryService.Result.SKIPPED_PROTECTED);
        assertThat(reservedCount(type)).isEqualTo(1);
    }

    @Test
    void buyerCancelIsOwnerOnlyIdempotentAndRestoresInventory() {
        String owner = "bc-" + UUID.randomUUID() + "@example.com";
        UUID type = newType(newPublishedEvent(), 10, 1);
        UUID r = hold(owner, type, 2);
        assertThatThrownBy(() -> buyerCancel.cancel(r, "intruder@example.com")).isInstanceOf(ReservationNotFoundException.class);
        assertThatThrownBy(() -> buyerCancel.cancel(UUID.randomUUID(), owner)).isInstanceOf(ReservationNotFoundException.class);
        assertThat(held(owner)).isEqualTo(2);

        var before = getReservation.getReservation(r, owner);
        assertThat(before.status()).isEqualTo("HELD");
        assertThat(before.canCancel()).isTrue();
        assertThat(before.canPay()).isTrue();
        assertThat(before.physicalTicketCount()).isEqualTo(2);
        assertThat(before.totalCents()).isEqualTo(20_002);
        assertThat(before.expiresAt()).isAfter(before.serverTime());

        buyerCancel.cancel(r, owner);
        buyerCancel.cancel(r, owner); // idempotent retry
        assertThat(reservedCount(type)).isZero();
        assertThat(getReservation.getReservation(r, owner).status()).isEqualTo("CANCELLED");
        assertThatThrownBy(() -> getReservation.getReservation(r, "intruder@example.com")).isInstanceOf(ReservationNotFoundException.class);
    }

    @Test
    void duplicateAndConcurrentCancellationReleaseExactlyOnce() throws Exception {
        String owner = "dup-" + UUID.randomUUID() + "@example.com";
        UUID type = newType(newPublishedEvent(), 10, 1);
        UUID r = hold(owner, type, 4);
        var results = race(8, java.util.Collections.nCopies(8, (Callable<Object>) () -> {
            buyerCancel.cancel(r, owner);
            return "ok";
        }));
        assertThat(results).allMatch("ok"::equals);
        assertThat(reservedCount(type)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id=? AND status='CANCELLED'", Long.class, r)).isEqualTo(4);
        assertThat(cancel.cancelReservation(new CancelReservationCommand(r, "again")))
                .isEqualTo(com.ticketing.catalog.application.port.CancelOutcome.NOTHING_TO_RELEASE);
    }

    @Test
    void theCanonicalPd16AllocationIsPersistedAcrossTheWholeReservation() {
        String owner = "pd16-" + UUID.randomUUID() + "@example.com";
        UUID type = newType(newPublishedEvent(), 10, 2); // unit price 10001, bundle of 2
        UUID r = hold(owner, type, 2);
        List<Long> prices = jdbc.queryForList("SELECT price_cents FROM tickets WHERE reservation_id=? ORDER BY id", Long.class, r);
        assertThat(prices).containsExactly(5_001L, 5_001L, 5_000L, 5_000L);
    }

    @Test
    void tcRes0203_sixtyBuyersRaceForTenTicketsAtMostTenWinAndCountersStayExact() throws Exception {
        UUID type = newType(newPublishedEvent(), 10, 1);
        List<Callable<UUID>> work = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            String owner = "race" + i + "-" + UUID.randomUUID() + "@example.com";
            work.add(() -> hold(owner, type, 1));
        }
        var results = race(24, work);
        assertThat(results.stream().filter(r -> r instanceof UUID)).hasSize(10);
        assertThat(results.stream().filter(r -> r instanceof Throwable && !(r instanceof com.ticketing.catalog.domain.exception.TicketTypeSoldOutException)))
                .as("only the intended sold-out refusals").isEmpty();
        assertThat(reservedCount(type)).isEqualTo(10);
        assertThat(heldTickets(type)).isEqualTo(10);
    }

    @Test
    void tcRes0503_paymentCreationAndBuyerCancelNeverBothWin() throws Exception {
        for (int round = 0; round < 15; round++) {
            String owner = "pc" + round + "-" + UUID.randomUUID() + "@example.com";
            UUID type = newType(newPublishedEvent(), 5, 1);
            UUID r = hold(owner, type, 1);
            var results = race(2, List.<Callable<Object>>of(
                    () -> pay.createPaymentRequest(new com.ticketing.payment.application.port.CreatePaymentRequestCommand(owner, r, "SUCCESS", "127.0.0.1", true)),
                    () -> { buyerCancel.cancel(r, owner); return "cancelled"; }));
            long payments = jdbc.queryForObject("SELECT count(*) FROM payment_requests WHERE reservation_id=? AND status IN ('PENDING','COMPLETED')", Long.class, r);
            long cancelledTickets = jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id=? AND status='CANCELLED'", Long.class, r);
            assertThat(payments > 0 && cancelledTickets > 0).as("round %d: payment captured AND hold released".formatted(round)).isFalse();
            if (payments > 0) {
                assertThat(results.get(1)).as("cancel must lose when a payment protects the hold").isInstanceOf(ReservationNotCancellableException.class);
                assertThat(reservedCount(type)).isEqualTo(1);
            } else {
                assertThat(cancelledTickets).isEqualTo(1);
                assertThat(reservedCount(type)).isZero();
            }
        }
    }

    @Test
    void anUnverifiedOwnerCanStillCancelAnExistingEligibleHold() {
        // TC-RES-05-04: cancel never consults e-mail verification (the controller does not require it; the service has no such check)
        String owner = "unverified-" + UUID.randomUUID() + "@example.com";
        UUID type = newType(newPublishedEvent(), 5, 1);
        UUID r = hold(owner, type, 2);
        buyerCancel.cancel(r, owner);
        assertThat(reservedCount(type)).isZero();
    }
}
