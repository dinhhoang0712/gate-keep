package com.ticketing;

import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.CancelReservationUseCase;
import com.ticketing.catalog.application.port.ConfirmReservationCommand;
import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.InviteGuestsUseCase;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.Guest;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.InviteGuestsCommand;
import com.ticketing.catalog.application.port.ListEventsUseCase;
import com.ticketing.catalog.application.port.ReservationResult;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.application.port.UpdateEventCommand;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.application.port.WaitlistUseCase;
import com.ticketing.catalog.domain.exception.TicketTypeSoldOutException;
import com.ticketing.catalog.domain.exception.TooManyActiveReservationsException;
import com.ticketing.catalog.domain.exception.WaitlistException;
import com.ticketing.catalog.domain.exception.EventNotOpenException;
import com.ticketing.catalog.domain.exception.InvalidEventChangeException;
import com.ticketing.catalog.domain.exception.InvalidEventInputException;
import com.ticketing.catalog.domain.exception.ReservationNotPayableException;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventCategory;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.shared.domain.Actor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BATCH-03 on real PostgreSQL 16 (Flyway V1..V14, ddl-auto=validate): V14 constraints, lifecycle rules, Event-first
 * lock protocol (cancel vs reserve race, queued FOR NO KEY UPDATE with FOR SHARE holders: TC-CONC-12) and the RB-1
 * financial protection. Needs Docker: {@code mvn verify -Dit.test=EventLifecyclePostgresIT} (or the whole suite).
 */
// Close this class's Spring context (and with it its PostgreSQL/Kafka Testcontainers) as soon as the class finishes, so only
// one set of containers is alive at a time instead of one per cached context until the JVM exits.
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@Import({TestcontainersConfiguration.class, LifecycleIT.KafkaTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "ticketing.payment.allow-force-outcome=true"
})
class EventLifecyclePostgresIT {

    private static final String ORG = "organizer@example.com";

    @Autowired CreateEventUseCase createEvent;
    @Autowired UpdateEventUseCase updateEvent;
    @Autowired ListEventsUseCase listEvents;
    @Autowired CreateTicketTypeUseCase createTicketType;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired InviteGuestsUseCase invite;
    @Autowired CreatePaymentRequestUseCase pay;
    @Autowired ConfirmReservationUseCase confirm;
    @Autowired WaitlistUseCase waitlist;
    @Autowired CancelReservationUseCase cancelReservation;
    @Autowired PaymentRequestRepositoryPort payments;
    @Autowired TicketTypeRepositoryPort types;
    @Autowired EventRepositoryPort events;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tm;

    private UUID newEvent() {
        return createEvent.createEvent(new CreateEventCommand("PG event " + UUID.randomUUID(), "Venue",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31)),
                ORG, "d", null, null)).getEventId();
    }

    private TicketType newType(UUID eventId, int quota, long price) {
        return createTicketType.createTicketType(new CreateTicketTypeCommand(eventId, "T-" + UUID.randomUUID(), price, quota,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, 1));
    }

    private ReservationResult reserveOne(UUID typeId, String owner) {
        return reserve.reserveTickets(new ReserveTicketCommand(owner, typeId, 1, "Holder", owner, null));
    }

    private Event cancel(UUID eventId, String reason) {
        return updateEvent.updateEvent(new UpdateEventCommand(eventId, null, null, null, null, null, null,
                EventStatus.CANCELLED, null, null, null, false, reason, "Admin@Example.com"));
    }

    private String ticketStatus(UUID ticketId) {
        return jdbc.queryForObject("SELECT status FROM tickets WHERE ticket_id = ?", String.class, ticketId);
    }

    private PaymentRequest savedPayment(UUID reservationId, String provider, long amount) {
        return payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(reservationId)
                .amountCents(amount).status(PaymentStatus.COMPLETED).provider(provider)
                .createdAt(Instant.now()).completedAt(Instant.now().minusSeconds(5)).build());
    }

    // ---------------------------------------------------------------- V14 schema (TC-DB)

    @Test
    void v14ColumnsAndConstraintsExistAndRejectInvalidRows() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 1000);
        assertThat(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_name='events' "
                + "AND column_name IN ('cancelled_at','cancel_reason','cancelled_by')", String.class)).hasSize(3);
        assertThat(jdbc.queryForObject("SELECT max(version::int) FROM flyway_schema_history WHERE success", Integer.class)).isGreaterThanOrEqualTo(14);

        assertThatThrownBy(() -> jdbc.update("UPDATE events SET status='BOGUS' WHERE event_id=?", eventId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE events SET category='JAZZ' WHERE event_id=?", eventId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE events SET category=NULL WHERE event_id=?", eventId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE events SET ends_at = starts_at WHERE event_id=?", eventId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE events SET cancel_reason='x' WHERE event_id=?", eventId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE ticket_types SET price_cents=-1 WHERE ticket_type_id=?", type.getTicketTypeId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE ticket_types SET valid_until = valid_from WHERE ticket_type_id=?", type.getTicketTypeId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE ticket_types SET name=? WHERE ticket_type_id=?", "x".repeat(121), type.getTicketTypeId())).isInstanceOf(DataIntegrityViolationException.class);
        // zero price is legitimate
        assertThat(jdbc.update("UPDATE ticket_types SET price_cents=0 WHERE ticket_type_id=?", type.getTicketTypeId())).isEqualTo(1);
    }

    // ---------------------------------------------------------------- lifecycle (TC-LC / TC-ERR)

    @Test
    void cancelRecordsMetadataAndRetryKeepsTheOriginalValues() {
        UUID eventId = newEvent();
        Event first = cancel(eventId, "  Artist withdrew  ");
        assertThat(first.getStatus()).isEqualTo(EventStatus.CANCELLED);
        Event stored = events.findByEventId(eventId).orElseThrow();
        assertThat(stored.getCancelReason()).isEqualTo("Artist withdrew");
        assertThat(stored.getCancelledBy()).isEqualTo("admin@example.com");
        Instant at = stored.getCancelledAt();
        assertThat(at).isNotNull();

        Event retry = cancel(eventId, "A different reason");
        assertThat(retry.getCancelReason()).isEqualTo("Artist withdrew");
        assertThat(events.findByEventId(eventId).orElseThrow().getCancelledAt()).isEqualTo(at);

        assertThatThrownBy(() -> updateEvent.updateEvent(new UpdateEventCommand(eventId, "Renamed", null, null, null, null, null, null)))
                .isInstanceOf(InvalidEventChangeException.class);
    }

    @Test
    void cancelWithoutAValidReasonIs400AndChangesNothing() {
        UUID eventId = newEvent();
        assertThatThrownBy(() -> cancel(eventId, "   ")).isInstanceOf(InvalidEventInputException.class);
        assertThatThrownBy(() -> cancel(eventId, null)).isInstanceOf(InvalidEventInputException.class);
        assertThatThrownBy(() -> cancel(eventId, "r".repeat(501))).isInstanceOf(InvalidEventInputException.class);
        assertThat(events.findByEventId(eventId).orElseThrow().getStatus()).isEqualTo(EventStatus.PUBLISHED);
        // 500 code points, some outside the BMP, is accepted
        assertThat(cancel(eventId, "🎵".repeat(500)).getStatus()).isEqualTo(EventStatus.CANCELLED);
    }

    @Test
    void anEndedEventCannotBeEditedPublishedOrCancelled() {
        UUID eventId = newEvent();
        jdbc.update("UPDATE events SET starts_at = now() - interval '3 hours', ends_at = now() - interval '2 hours' WHERE event_id=?", eventId);
        assertThatThrownBy(() -> updateEvent.updateEvent(new UpdateEventCommand(eventId, "New", null, null, null, null, null, null)))
                .isInstanceOf(InvalidEventChangeException.class);
        assertThatThrownBy(() -> cancel(eventId, "too late")).isInstanceOf(InvalidEventChangeException.class);
        assertThatThrownBy(() -> newType(eventId, 5, 1000)).isInstanceOf(InvalidEventChangeException.class);
        assertThat(events.findByEventId(eventId).orElseThrow().getStatus()).isEqualTo(EventStatus.PUBLISHED);
    }

    @Test
    void datesAreLockedOnceAnyTicketExistsButOtherFieldsStayEditable() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 1000);
        Event before = events.findByEventId(eventId).orElseThrow();
        reserveOne(type.getTicketTypeId(), "buyer1@example.com");
        assertThatThrownBy(() -> updateEvent.updateEvent(new UpdateEventCommand(eventId, null, null, null, null,
                before.getStartsAt().plusSeconds(60), before.getEndsAt().plusSeconds(60), null)))
                .isInstanceOf(InvalidEventChangeException.class);
        assertThat(updateEvent.updateEvent(new UpdateEventCommand(eventId, "Renamed", null, null, null, null, null, null)).getName())
                .isEqualTo("Renamed");
        // re-sending the unchanged dates is not a date change
        assertThat(updateEvent.updateEvent(new UpdateEventCommand(eventId, null, null, null, null,
                before.getStartsAt(), before.getEndsAt(), null)).getStartsAt()).isEqualTo(before.getStartsAt());
    }

    @Test
    void nothingNewCanBeSoldOrIssuedForACancelledEvent() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 1000);
        ReservationResult held = reserveOne(type.getTicketTypeId(), "held@example.com");
        cancel(eventId, "weather");
        assertThatThrownBy(() -> reserveOne(type.getTicketTypeId(), "late@example.com")).isInstanceOf(EventNotOpenException.class);
        assertThatThrownBy(() -> invite.inviteGuests(new InviteGuestsCommand(eventId, type.getTicketTypeId(),
                List.of(new Guest("G", "g@example.com")), ORG))).isInstanceOf(EventNotOpenException.class);
        assertThatThrownBy(() -> newType(eventId, 5, 1000)).isInstanceOf(InvalidEventChangeException.class);
        // a hold that existed before cancellation cannot start a new payment
        assertThatThrownBy(() -> pay.createPaymentRequest(new CreatePaymentRequestCommand("held@example.com", held.reservationId(), "COMPLETED")))
                .isInstanceOf(ReservationNotPayableException.class);
        assertThat(payments.findByReservationId(held.reservationId())).isEmpty();
    }

    // ---------------------------------------------------------------- catalog queries (TC-LIST)

    @Test
    void pagedCatalogUsesTheSamePredicateForCountAndDataWithStableSort() {
        String tag = "Paged" + UUID.randomUUID().toString().substring(0, 8);
        for (int i = 0; i < 5; i++) {
            Event e = createEvent.createEvent(new CreateEventCommand(tag + " show " + i, "Hall",
                    Instant.now().plus(Duration.ofDays(10 + i)), Instant.now().plus(Duration.ofDays(10 + i)).plusSeconds(3600),
                    ORG, "d", null, EventStatus.PUBLISHED, i < 3 ? EventCategory.MUSIC : EventCategory.ARTS, null, null));
            assertThat(e.getEventId()).isNotNull();
        }
        // one DRAFT and one cancelled never appear publicly
        createEvent.createEvent(new CreateEventCommand(tag + " draft", "Hall", Instant.now().plus(Duration.ofDays(9)),
                Instant.now().plus(Duration.ofDays(9)).plusSeconds(3600), ORG, "d", null, EventStatus.DRAFT));
        UUID toCancel = createEvent.createEvent(new CreateEventCommand(tag + " gone", "Hall", Instant.now().plus(Duration.ofDays(8)),
                Instant.now().plus(Duration.ofDays(8)).plusSeconds(3600), ORG, "d", null, null)).getEventId();
        cancel(toCancel, "gone");

        var page0 = listEvents.listPublicEventsPage(tag.toLowerCase(), null, 0, 2);
        var page1 = listEvents.listPublicEventsPage(tag.toLowerCase(), null, 1, 2);
        var page2 = listEvents.listPublicEventsPage(tag.toLowerCase(), null, 2, 2);
        assertThat(page0.totalElements()).isEqualTo(5);
        assertThat(page0.content()).hasSize(2);
        assertThat(page2.content()).hasSize(1);
        List<Event> all = new ArrayList<>(page0.content());
        all.addAll(page1.content());
        all.addAll(page2.content());
        assertThat(all).extracting(Event::getStartsAt).isSorted();
        assertThat(all).extracting(Event::getEventId).doesNotHaveDuplicates();

        var music = listEvents.listPublicEventsPage(tag, EventCategory.MUSIC, 0, 20);
        assertThat(music.totalElements()).isEqualTo(3);
        assertThat(music.content()).allMatch(e -> e.getCategory() == EventCategory.MUSIC);
        assertThat(listEvents.listPublicEventsPage(tag + "%", null, 0, 20).totalElements()).isZero(); // wildcard is literal

        var manage = listEvents.listManageableEventsPage(new Actor(ORG, false, true), tag, null, null, EventRepositoryPort.ManageSort.START_DESC, 0, 20);
        assertThat(manage.totalElements()).isEqualTo(7);
        assertThat(manage.content()).extracting(Event::getStartsAt).isSortedAccordingTo(java.util.Comparator.reverseOrder());
        // the other whitelisted orders, against the real database: newest created first (the default) and earliest start first
        var newest = listEvents.listManageableEventsPage(new Actor(ORG, false, true), tag, null, null, EventRepositoryPort.ManageSort.NEWEST, 0, 20);
        assertThat(newest.content()).extracting(Event::getCreatedAt).isSortedAccordingTo(java.util.Comparator.reverseOrder());
        var startAsc = listEvents.listManageableEventsPage(new Actor(ORG, false, true), tag, null, null, EventRepositoryPort.ManageSort.START_ASC, 0, 20);
        assertThat(startAsc.content()).extracting(Event::getStartsAt).isSorted();
        assertThat(newest.content()).extracting(Event::getEventId).containsExactlyInAnyOrderElementsOf(
                manage.content().stream().map(Event::getEventId).toList());
        assertThat(listEvents.listManageableEventsPage(new Actor("other@example.com", false, true), tag, null, null, EventRepositoryPort.ManageSort.NEWEST, 0, 20).totalElements()).isZero();
        assertThat(listEvents.listManageableEventsPage(new Actor(ORG.toUpperCase(), false, true), tag, EventStatus.DRAFT, null, EventRepositoryPort.ManageSort.NEWEST, 0, 20).totalElements()).isEqualTo(1);
    }

    @Test
    void minAvailablePriceIsOneGroupedLookupIgnoringSoldOutTypesAndEventsWithoutTypes() {
        UUID withTypes = newEvent();
        UUID noTypes = newEvent();
        UUID soldOutOnly = newEvent();
        newType(withTypes, 5, 90_000);
        newType(withTypes, 5, 40_000);
        TicketType cheapSoldOut = newType(withTypes, 1, 10_000);
        reserveOne(cheapSoldOut.getTicketTypeId(), "minprice@example.com");
        TicketType only = newType(soldOutOnly, 1, 5_000);
        reserveOne(only.getTicketTypeId(), "minprice2@example.com");

        var prices = events.findMinAvailablePriceCents(List.of(withTypes, noTypes, soldOutOnly));
        assertThat(prices).containsEntry(withTypes, 40_000L).doesNotContainKeys(noTypes, soldOutOnly);
        assertThat(events.findMinAvailablePriceCents(List.of())).isEmpty();
    }

    // ---------------------------------------------------------------- locks (TC-CONC)

    @Test
    void cancelRacingManyReservationsNeverAdmitsASaleAfterCancellationAndNeverDeadlocks() throws Exception {
        for (int r = 0; r < 3; r++) {
            final int round = r;
            UUID eventId = newEvent();
            TicketType type = newType(eventId, 100, 1000);
            int buyers = 12;
            ExecutorService pool = Executors.newFixedThreadPool(buyers + 1);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Boolean>> sales = new ArrayList<>();
            for (int i = 0; i < buyers; i++) {
                String owner = "race" + round + "-" + i + "@example.com";
                sales.add(pool.submit(() -> {
                    go.await();
                    try {
                        reserveOne(type.getTicketTypeId(), owner);
                        return true;
                    } catch (EventNotOpenException e) {
                        return false;
                    }
                }));
            }
            Future<Event> canceller = pool.submit(() -> {
                go.await();
                Thread.sleep(15);
                return cancel(eventId, "race " + round);
            });
            go.countDown();
            assertThat(canceller.get(30, TimeUnit.SECONDS).getStatus()).isEqualTo(EventStatus.CANCELLED);
            int sold = 0;
            for (Future<Boolean> f : sales) {
                if (f.get(30, TimeUnit.SECONDS)) sold++;
            }
            pool.shutdownNow();

            Long late = jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id=? AND created_at > "
                    + "(SELECT cancelled_at FROM events WHERE event_id=?)", Long.class, eventId, eventId);
            assertThat(late).as("tickets created after the cancellation instant").isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id=?", Long.class, eventId)).isEqualTo((long) sold);
            assertThat(types.findByTicketTypeId(type.getTicketTypeId()).orElseThrow().getReservedCount()).isEqualTo(sold);
        }
    }

    /**
     * TC-CONC-12 (PostgreSQL 16, with the per-event admission gate): a shared holder (a reserve in flight), a waiting
     * cancel and a LATER shared request. Row locks alone let the later SHARE join the holder and starve the cancel; the
     * advisory gate makes the later request queue BEHIND the waiting cancel. Expected: the cancel is admitted right after
     * the holder, the later reserve is then refused (event cancelled), nothing deadlocks and nothing is sold after the cancel.
     */
    @Test
    void laterSharedRequestQueuesBehindAWaitingCancelAndNothingDeadlocks() throws Exception {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 10, 1000);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        CountDownLatch holderHasShare = new CountDownLatch(1);
        CountDownLatch releaseHolder = new CountDownLatch(1);
        TransactionTemplate tx = new TransactionTemplate(tm);

        Future<String> holder = pool.submit(() -> tx.execute(s -> {
            events.lockShared(eventId).orElseThrow();
            holderHasShare.countDown();
            await(releaseHolder);
            types.findByTicketTypeIdForUpdate(type.getTicketTypeId()).orElseThrow(); // L3 strictly after L1
            return "holder-done";
        }));
        assertThat(holderHasShare.await(10, TimeUnit.SECONDS)).isTrue();

        Future<Event> canceller = pool.submit(() -> cancel(eventId, "conc-12"));
        Thread.sleep(700);
        assertThat(canceller.isDone()).as("cancel must wait for the shared holder").isFalse();

        Future<ReservationResult> late = pool.submit(() -> reserveOne(type.getTicketTypeId(), "late12@example.com"));
        Thread.sleep(700);
        assertThat(late.isDone()).as("a later shared request queues behind the waiting cancel").isFalse();

        releaseHolder.countDown();
        assertThat(holder.get(20, TimeUnit.SECONDS)).isEqualTo("holder-done");
        assertThat(canceller.get(20, TimeUnit.SECONDS).getStatus()).isEqualTo(EventStatus.CANCELLED);
        assertThatThrownBy(() -> late.get(20, TimeUnit.SECONDS)).hasCauseInstanceOf(EventNotOpenException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id=?", Long.class, eventId)).isZero();
        pool.shutdownNow();
    }

    @Test
    void anEditHoldingTheEventLockBlocksTicketTypeCreationUntilItCommits() throws Exception {
        UUID eventId = newEvent();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        TransactionTemplate tx = new TransactionTemplate(tm);
        Future<?> editor = pool.submit(() -> tx.execute(s -> {
            events.lockForLifecycle(eventId).orElseThrow();
            locked.countDown();
            await(release);
            return null;
        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
        Future<TicketType> creator = pool.submit(() -> newType(eventId, 5, 1000));
        Thread.sleep(600);
        assertThat(creator.isDone()).isFalse();
        release.countDown();
        editor.get(10, TimeUnit.SECONDS);
        assertThat(creator.get(10, TimeUnit.SECONDS).getEventId()).isEqualTo(eventId);
        pool.shutdownNow();
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) throw new IllegalStateException("latch timeout");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- F04-03 counter freshness

    /**
     * The second reserve takes only a scalar preview (eventId, bundleSize) before the locks, then blocks on the ticket-type
     * row. Once the first transaction commits it must read the COMMITTED counters (no stale managed entity): the type holds
     * exactly two reservations and the third attempt is sold out. A stale read would show reservedCount 1 with 2 tickets.
     */
    @Test
    void aReserveWaitingOnTheTicketTypeLockSeesTheCommittedCountersAndLosesNoUpdate() throws Exception {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 2, 1000);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch firstHolds = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        TransactionTemplate tx = new TransactionTemplate(tm);

        Future<ReservationResult> first = pool.submit(() -> tx.execute(s -> {
            ReservationResult r = reserveOne(type.getTicketTypeId(), "fresh1@example.com"); // joins this outer transaction
            firstHolds.countDown();
            await(releaseFirst);
            return r;
        }));
        assertThat(firstHolds.await(15, TimeUnit.SECONDS)).isTrue();

        Future<ReservationResult> second = pool.submit(() -> reserveOne(type.getTicketTypeId(), "fresh2@example.com"));
        Thread.sleep(800);
        assertThat(second.isDone()).as("second reserve waits for the ticket-type row lock").isFalse();
        releaseFirst.countDown();
        first.get(20, TimeUnit.SECONDS);
        second.get(20, TimeUnit.SECONDS);

        assertThat(types.findByTicketTypeId(type.getTicketTypeId()).orElseThrow().getReservedCount()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE ticket_type_id=? AND status='RESERVED'", Long.class, type.getTicketTypeId())).isEqualTo(2L);
        assertThatThrownBy(() -> reserveOne(type.getTicketTypeId(), "fresh3@example.com")).isInstanceOf(TicketTypeSoldOutException.class);
        pool.shutdownNow();
    }

    // ---------------------------------------------------------------- bounded contention (cancel vs repeated reservations)

    /**
     * Cancel under sustained reservation load (8 buyer threads), two profiles. MEASURED on PostgreSQL 16: a new FOR SHARE joins
     * the existing shared holders instead of queueing behind the waiting FOR NO KEY UPDATE, so the cancel can be starved for
     * as long as buyers keep overlapping (observed: ~18.6 s with a 25 ms pause per buyer; not finished after 8 s when
     * saturating, finished ~50 ms after the load dropped). The test therefore does NOT assert a latency bound; it records the
     * observation and asserts what must hold regardless: no deadlock, the cancel completes once the load drops, nothing is
     * sold after the cancellation instant, and the counters match the persisted tickets.
     */
    @Test
    void cancellationUnderPacedReservationLoadCompletesAndNothingIsSoldAfterIt() throws Exception {
        runCancelUnderLoad(25);
    }

    @Test
    void cancellationUnderSaturatingReservationLoadIsDeadlockFreeAndCompletesOnceLoadDrops() throws Exception {
        runCancelUnderLoad(0);
    }

    private void runCancelUnderLoad(long pauseMillis) throws Exception {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 100_000, 1000);
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads + 1);
        java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicLong sales = new java.util.concurrent.atomic.AtomicLong();
        java.util.concurrent.atomic.AtomicLong rejected = new java.util.concurrent.atomic.AtomicLong();
        List<Future<?>> workers = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final int id = t;
            workers.add(pool.submit(() -> {
                int n = 0;
                while (!stop.get()) {
                    try {
                        reserveOne(type.getTicketTypeId(), "load" + id + "-" + (n++) + "-" + UUID.randomUUID() + "@example.com");
                        sales.incrementAndGet();
                    } catch (EventNotOpenException e) {
                        rejected.incrementAndGet();
                        break;
                    }
                    if (pauseMillis > 0) Thread.sleep(pauseMillis);
                }
                return null;
            }));
        }
        Thread.sleep(1500); // let load build up
        long soldBefore = sales.get();
        long t0 = System.nanoTime();
        Future<Event> canceller = pool.submit(() -> cancel(eventId, "load test"));
        Event cancelled = null;
        boolean doneUnderLoad = true;
        try {
            cancelled = canceller.get(8, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            doneUnderLoad = false;
        }
        long millisUnderLoad = (System.nanoTime() - t0) / 1_000_000;
        stop.set(true); // load drops
        if (cancelled == null) {
            cancelled = canceller.get(30, TimeUnit.SECONDS); // must complete: nobody is deadlocked
        }
        long totalMillis = (System.nanoTime() - t0) / 1_000_000;
        for (Future<?> w : workers) {
            w.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        System.out.println("BATCH03-CONTENTION pauseMs=" + pauseMillis + " completedUnderLoad=" + doneUnderLoad
                + " millisWaitedUnderLoad=" + millisUnderLoad + " totalCancelMillis=" + totalMillis
                + " salesBeforeCancel=" + soldBefore + " totalSales=" + sales.get() + " rejectedAfterCancel=" + rejected.get());
        assertThat(cancelled.getStatus()).isEqualTo(EventStatus.CANCELLED);
        assertThat(soldBefore).as("load was actually running").isGreaterThan(20);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id=? AND created_at > "
                + "(SELECT cancelled_at FROM events WHERE event_id=?)", Long.class, eventId, eventId)).isZero();
        long persisted = jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id=? AND status='RESERVED'", Long.class, eventId);
        assertThat(persisted).isEqualTo(sales.get());
        assertThat(types.findByTicketTypeId(type.getTicketTypeId()).orElseThrow().getReservedCount()).isEqualTo((int) persisted);
    }

    // ---------------------------------------------------------------- waitlist join vs cancel

    @Test
    void joiningTheWaitlistRacingACancellationNeverCreatesAnEntryAfterTheCancellation() throws Exception {
        for (int r = 0; r < 3; r++) {
            UUID eventId = newEvent();
            TicketType type = newType(eventId, 1, 1000);
            reserveOne(type.getTicketTypeId(), "holder" + r + "@example.com"); // sold out, so joining is the valid action
            int joiners = 4;
            final int round = r;
            ExecutorService pool = Executors.newFixedThreadPool(joiners + 1);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Boolean>> joins = new ArrayList<>();
            for (int i = 0; i < joiners; i++) {
                String owner = "wl" + round + "-" + i + "@example.com";
                joins.add(pool.submit(() -> {
                    go.await();
                    try {
                        waitlist.join(new WaitlistUseCase.JoinWaitlistCommand(owner, type.getTicketTypeId(), 1, "W", owner));
                        return true;
                    } catch (WaitlistException e) {
                        return false;
                    }
                }));
            }
            Future<Event> canceller = pool.submit(() -> {
                go.await();
                Thread.sleep(10);
                return cancel(eventId, "wl race " + round);
            });
            go.countDown();
            assertThat(canceller.get(30, TimeUnit.SECONDS).getStatus()).isEqualTo(EventStatus.CANCELLED);
            long joined = 0;
            for (Future<Boolean> f : joins) {
                if (f.get(30, TimeUnit.SECONDS)) joined++;
            }
            pool.shutdownNow();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM waitlist_entries WHERE ticket_type_id=? AND created_at > "
                    + "(SELECT cancelled_at FROM events WHERE event_id=?)", Long.class, type.getTicketTypeId(), eventId)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM waitlist_entries WHERE ticket_type_id=?", Long.class, type.getTicketTypeId())).isEqualTo(joined);
        }
        // and a join issued after the cancellation committed is refused
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 1, 1000);
        reserveOne(type.getTicketTypeId(), "holderX@example.com");
        cancel(eventId, "closed");
        assertThatThrownBy(() -> waitlist.join(new WaitlistUseCase.JoinWaitlistCommand("late@example.com", type.getTicketTypeId(), 1, "L", "late@example.com")))
                .isInstanceOf(WaitlistException.class);
    }

    // ---------------------------------------------------------------- RB-1 (TC-FIN)

    @Test
    void capturedButUnfulfilledPaymentBecomesARefundObligationWhenTheEventIsCancelled() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 50_000);
        ReservationResult r = reserveOne(type.getTicketTypeId(), "rb1@example.com");
        PaymentRequest captured = savedPayment(r.reservationId(), "MOCK", r.totalCents()); // captured, not yet fulfilled (no Kafka event involved)
        PaymentRequest storedBefore = payments.findByReservationId(r.reservationId()).orElseThrow();
        cancel(eventId, "venue closed");

        confirm.confirmReservation(new ConfirmReservationCommand(r.reservationId()));
        confirm.confirmReservation(new ConfirmReservationCommand(r.reservationId())); // idempotent retry

        PaymentRequest after = payments.findByReservationId(r.reservationId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(PaymentStatus.REFUND_REQUIRED);
        assertThat(after.getAmountCents()).isEqualTo(r.totalCents());
        assertThat(after.getFailureReason()).contains("cancelled");
        // capture evidence and identifiers are preserved; only the status moved
        assertThat(after.getPaymentRequestId()).isEqualTo(captured.getPaymentRequestId());
        assertThat(after.getId()).isEqualTo(captured.getId());
        assertThat(after.getProvider()).isEqualTo("MOCK");
        assertThat(after.getCompletedAt()).isEqualTo(storedBefore.getCompletedAt()); // compared with the persisted value (PostgreSQL rounds to microseconds)
        assertThat(after.getRefundedAt()).as("never falsely REFUNDED").isNull();
        // durable and queryable, and out of the issuance-recovery loop
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_requests WHERE reservation_id=? AND status='REFUND_REQUIRED'", Long.class, r.reservationId())).isEqualTo(1L);
        assertThat(payments.findPaidReservationsAwaitingIssuance(Instant.now(), 0, Long.MAX_VALUE, 1000))
                .extracting(PaymentRequest::getReservationId).doesNotContain(r.reservationId());
        assertThat(ticketStatus(r.tickets().get(0).getTicketId())).isEqualTo("RESERVED"); // no admission right was granted
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id=? AND qr_payload IS NOT NULL", Long.class, r.reservationId())).isZero();

        // the obligation no longer protects the hold, so the normal release path frees the quota
        cancelReservation.cancelReservation(new CancelReservationCommand(r.reservationId(), "expired"));
        assertThat(ticketStatus(r.tickets().get(0).getTicketId())).isEqualTo("CANCELLED");
        assertThat(types.findByTicketTypeId(type.getTicketTypeId()).orElseThrow().getReservedCount()).isZero();
        // releasing again must not release twice
        cancelReservation.cancelReservation(new CancelReservationCommand(r.reservationId(), "expired again"));
        assertThat(types.findByTicketTypeId(type.getTicketTypeId()).orElseThrow().getReservedCount()).isZero();
        assertThat(payments.findByReservationId(r.reservationId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.REFUND_REQUIRED);
    }

    @Test
    void aPendingPaymentKeepsProtectingItsHoldAfterTheEventIsCancelled() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 50_000);
        ReservationResult r = reserveOne(type.getTicketTypeId(), "pending@example.com");
        payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(r.reservationId())
                .amountCents(r.totalCents()).status(PaymentStatus.PENDING).provider("MOCK").createdAt(Instant.now()).build());
        cancel(eventId, "venue closed");

        confirm.confirmReservation(new ConfirmReservationCommand(r.reservationId())); // not COMPLETED: nothing to do
        cancelReservation.cancelReservation(new CancelReservationCommand(r.reservationId(), "expiry sweep"));

        assertThat(payments.findByReservationId(r.reservationId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(ticketStatus(r.tickets().get(0).getTicketId())).isEqualTo("RESERVED"); // still protected, inventory not released
        assertThat(types.findByTicketTypeId(type.getTicketTypeId()).orElseThrow().getReservedCount()).isEqualTo(1);
    }

    @Test
    void aFreeReservationOfACancelledEventIsReleasedAndNeverTurnedIntoARefund() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 0);
        ReservationResult r = reserveOne(type.getTicketTypeId(), "free@example.com");
        savedPayment(r.reservationId(), "FREE", 0);
        cancel(eventId, "venue closed");

        confirm.confirmReservation(new ConfirmReservationCommand(r.reservationId()));

        assertThat(payments.findByReservationId(r.reservationId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(ticketStatus(r.tickets().get(0).getTicketId())).isEqualTo("CANCELLED");
        assertThat(types.findByTicketTypeId(type.getTicketTypeId()).orElseThrow().getReservedCount()).isZero();
    }

    @Test
    void aReservationAlreadyFulfilledIsNeverReclassifiedByACancellation() {
        UUID eventId = newEvent();
        TicketType type = newType(eventId, 5, 50_000);
        ReservationResult r = reserveOne(type.getTicketTypeId(), "done@example.com");
        savedPayment(r.reservationId(), "MOCK", r.totalCents());
        confirm.confirmReservation(new ConfirmReservationCommand(r.reservationId())); // event still open: fulfils
        assertThat(ticketStatus(r.tickets().get(0).getTicketId())).isEqualTo("ISSUED");

        cancel(eventId, "later cancellation");
        confirm.confirmReservation(new ConfirmReservationCommand(r.reservationId()));

        assertThat(ticketStatus(r.tickets().get(0).getTicketId())).isEqualTo("ISSUED");
        assertThat(payments.findByReservationId(r.reservationId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(types.findByTicketTypeId(type.getTicketTypeId()).orElseThrow().getIssuedCount()).isEqualTo(1);
    }
}
