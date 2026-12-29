package com.ticketing;

import com.ticketing.catalog.application.port.CreateEventCommand;
import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.ConfirmReservationCommand;
import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.InviteGuestsUseCase;
import com.ticketing.catalog.domain.exception.InvalidEventChangeException;
import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import com.ticketing.payment.application.port.PaymentRequestRepositoryPort;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.application.port.UpdateEventCommand;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.domain.exception.EventNotOpenException;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.catalog.infrastructure.persistence.EventRepositoryAdapter;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Event cancellation under SUSTAINED reservation traffic on PostgreSQL 16, with before/after measurement of the per-event
 * admission gate. Same workload for every mode: N buyer threads reserve continuously (no pause), the event is cancelled after
 * a 1.5 s warm-up and the buyers keep running until the cancel has returned (traffic is NOT stopped to let it finish).
 * Results are appended to target/contention/results.jsonl for the evidence pack.
 * Modes: off (row locks only = behaviour before the fix), exclusive (every participant exclusive), shared (default).
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, LifecycleIT.KafkaTestConfig.class})
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=false",
        "ticketing.payment.allow-force-outcome=true"
})
// Close this class's Spring context (and its PostgreSQL/Kafka Testcontainers) when the class finishes.
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
class EventAdmissionContentionIT {

    private static final String ORG = "organizer@example.com";
    private static final Path RESULTS = Path.of("target", "contention", "results.jsonl");

    @Autowired CreateEventUseCase createEvent;
    @Autowired UpdateEventUseCase updateEvent;
    @Autowired CreateTicketTypeUseCase createTicketType;
    @Autowired ReserveTicketUseCase reserve;
    @Autowired TicketTypeRepositoryPort types;
    @Autowired EventRepositoryAdapter eventAdapter;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired InviteGuestsUseCase invite;
    @Autowired CreatePaymentRequestUseCase pay;
    @Autowired ConfirmReservationUseCase confirm;
    @Autowired PaymentRequestRepositoryPort payments;
    @Autowired PlatformTransactionManager tm;

    private record Result(String mode, int workers, int round, boolean cancelCompleted, long cancelMillis, long sales, double salesPerSecond,
                          double p50Ms, double p95Ms, double maxMs, int unexpectedErrors, int hikariMaxActive, int hikariMaxAwaiting,
                          int maxEventRowNkuWaiting, int maxAdvisoryGateWaiting, int maxTicketTypeRowWaiting, long ticketsAfterCancel, boolean countersMatch) {
        String json() {
            return String.format(java.util.Locale.ROOT,
                    "{\"mode\":\"%s\",\"workers\":%d,\"round\":%d,\"cancelCompleted\":%b,\"cancelMillis\":%d,\"sales\":%d,\"salesPerSecond\":%.1f,"
                            + "\"reservationP50Ms\":%.1f,\"reservationP95Ms\":%.1f,\"reservationMaxMs\":%.1f,\"unexpectedErrors\":%d,"
                            + "\"hikariMaxActive\":%d,\"hikariMaxThreadsAwaiting\":%d,\"maxEventRowNkuWaiting\":%d,\"maxAdvisoryGateWaiting\":%d,\"maxTicketTypeRowWaiting\":%d,"
                            + "\"ticketsAfterCancel\":%d,\"countersMatch\":%b}",
                    mode, workers, round, cancelCompleted, cancelMillis, sales, salesPerSecond, p50Ms, p95Ms, maxMs, unexpectedErrors,
                    hikariMaxActive, hikariMaxAwaiting, maxEventRowNkuWaiting, maxAdvisoryGateWaiting, maxTicketTypeRowWaiting, ticketsAfterCancel, countersMatch);
        }
    }

    private void setMode(String mode) {
        ReflectionTestUtils.setField(AopProxyUtils.getSingletonTarget(eventAdapter) == null ? eventAdapter : AopProxyUtils.getSingletonTarget(eventAdapter), "gateMode", mode);
    }

    private UUID newEvent() {
        return createEvent.createEvent(new CreateEventCommand("Contention " + UUID.randomUUID(), "V",
                Instant.now().plus(Duration.ofDays(30)), Instant.now().plus(Duration.ofDays(31)), ORG, "d", null, null)).getEventId();
    }

    private TicketType newType(UUID eventId) {
        return createTicketType.createTicketType(new CreateTicketTypeCommand(eventId, "T-" + UUID.randomUUID(), 1000, 1_000_000,
                Instant.now().minusSeconds(60), Instant.now().plus(Duration.ofDays(31)), 1, 1));
    }

    private void cancel(UUID eventId, String reason) {
        updateEvent.updateEvent(new UpdateEventCommand(eventId, null, null, null, null, null, null, EventStatus.CANCELLED,
                null, null, null, false, reason, "admin@example.com"));
    }

    private static double percentile(List<Long> sortedNanos, double p) {
        if (sortedNanos.isEmpty()) return 0;
        int idx = Math.min(sortedNanos.size() - 1, (int) Math.ceil(p * sortedNanos.size()) - 1);
        return sortedNanos.get(Math.max(0, idx)) / 1_000_000.0;
    }

    /** Samples, from a dedicated (non-pooled) connection, the Hikari pool and sessions waiting on a lock for the cancel statement. */
    private final class Sampler implements AutoCloseable {
        final AtomicBoolean stop = new AtomicBoolean();
        final AtomicInteger maxActive = new AtomicInteger();
        final AtomicInteger maxAwaiting = new AtomicInteger();
        final AtomicInteger maxEventRowWaiting = new AtomicInteger();
        final AtomicInteger maxGateWaiting = new AtomicInteger();
        final AtomicInteger maxTicketTypeWaiting = new AtomicInteger();
        final Thread thread;

        Sampler() {
            thread = new Thread(() -> {
                HikariDataSource h = unwrap();
                try (Connection c = DriverManager.getConnection(h.getJdbcUrl(), h.getUsername(), h.getPassword());
                     Statement st = c.createStatement()) {
                    while (!stop.get()) {
                        var mx = h.getHikariPoolMXBean();
                        if (mx != null) {
                            maxActive.accumulateAndGet(mx.getActiveConnections(), Math::max);
                            maxAwaiting.accumulateAndGet(mx.getThreadsAwaitingConnection(), Math::max);
                        }
                        try (ResultSet rs = st.executeQuery("SELECT "
                                + "count(*) FILTER (WHERE query ILIKE '%from events%' AND query ILIKE '%for no key update%'), "
                                + "count(*) FILTER (WHERE query ILIKE '%pg_advisory_xact_lock%'), "
                                + "count(*) FILTER (WHERE query ILIKE '%from ticket_types%') "
                                + "FROM pg_stat_activity WHERE datname = current_database() AND wait_event_type = 'Lock'")) {
                            rs.next();
                            maxEventRowWaiting.accumulateAndGet(rs.getInt(1), Math::max);
                            maxGateWaiting.accumulateAndGet(rs.getInt(2), Math::max);
                            maxTicketTypeWaiting.accumulateAndGet(rs.getInt(3), Math::max);
                        }
                        Thread.sleep(100);
                    }
                } catch (Exception ignored) {
                    // sampling is best effort
                }
            }, "contention-sampler");
            thread.setDaemon(true);
            thread.start();
        }

        private HikariDataSource unwrap() {
            try {
                return dataSource.unwrap(HikariDataSource.class);
            } catch (java.sql.SQLException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void close() throws InterruptedException {
            stop.set(true);
            thread.join(2000);
        }
    }

    private Result runScenario(String mode, int workers, int round) throws Exception {
        setMode(mode);
        UUID eventId = newEvent();
        TicketType type = newType(eventId);
        ExecutorService pool = Executors.newFixedThreadPool(workers + 1);
        AtomicBoolean cancelDone = new AtomicBoolean();
        AtomicBoolean hardStop = new AtomicBoolean();
        AtomicLong sales = new AtomicLong();
        AtomicInteger unexpected = new AtomicInteger();
        List<List<Long>> latencies = new ArrayList<>();
        List<Future<?>> buyers = new ArrayList<>();
        long start = System.nanoTime();
        try (Sampler sampler = new Sampler()) {
            for (int w = 0; w < workers; w++) {
                final int id = w;
                List<Long> mine = new ArrayList<>();
                latencies.add(mine);
                buyers.add(pool.submit(() -> {
                    int n = 0;
                    while (!hardStop.get()) {
                        long t0 = System.nanoTime();
                        try {
                            reserve.reserveTickets(new ReserveTicketCommand("c" + id + "-" + (n++) + "-" + UUID.randomUUID() + "@example.com",
                                    type.getTicketTypeId(), 1, "H", "h@example.com", null));
                            mine.add(System.nanoTime() - t0);
                            sales.incrementAndGet();
                        } catch (EventNotOpenException closed) {
                            return null; // the cancellation committed: this buyer is refused, as intended
                        } catch (Throwable t) {
                            unexpected.incrementAndGet();
                            if (unexpected.get() > 50) return null;
                        }
                    }
                    return null;
                }));
            }
            Thread.sleep(1500); // warm-up under full load
            long cancelStart = System.nanoTime();
            Future<?> canceller = pool.submit(() -> {
                cancel(eventId, "contention " + mode + "/" + workers + "/" + round);
                cancelDone.set(true);
                return null;
            });
            boolean completed = true;
            try {
                canceller.get(30, TimeUnit.SECONDS); // bounded; buyers are NOT stopped to let it finish
            } catch (TimeoutException e) {
                completed = false;
            }
            long cancelMillis = (System.nanoTime() - cancelStart) / 1_000_000;
            long elapsedNanos = System.nanoTime() - start;
            hardStop.set(true);
            for (Future<?> b : buyers) {
                b.get(60, TimeUnit.SECONDS);
            }
            if (!completed) {
                canceller.get(60, TimeUnit.SECONDS); // after the traffic stops it must finish: no deadlock
            }
            pool.shutdownNow();

            List<Long> all = new ArrayList<>();
            latencies.forEach(all::addAll);
            Collections.sort(all);
            long after = jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id=? AND created_at > (SELECT cancelled_at FROM events WHERE event_id=?)",
                    Long.class, eventId, eventId);
            long persisted = jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id=? AND status='RESERVED'", Long.class, eventId);
            boolean counters = types.findByTicketTypeId(type.getTicketTypeId()).orElseThrow().getReservedCount() == persisted && persisted == sales.get();
            Result r = new Result(mode, workers, round, completed, cancelMillis, sales.get(),
                    sales.get() / (elapsedNanos / 1_000_000_000.0), percentile(all, 0.50), percentile(all, 0.95),
                    all.isEmpty() ? 0 : all.get(all.size() - 1) / 1_000_000.0, unexpected.get(), sampler.maxActive.get(),
                    sampler.maxAwaiting.get(), sampler.maxEventRowWaiting.get(), sampler.maxGateWaiting.get(), sampler.maxTicketTypeWaiting.get(), after, counters);
            record(r);
            return r;
        }
    }

    private static synchronized void record(Result r) throws IOException {
        Files.createDirectories(RESULTS.getParent());
        Files.writeString(RESULTS, r.json() + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        System.out.println("GATE-METRICS " + r.json());
    }

    private static void assertInvariants(Result r) {
        assertThat(r.ticketsAfterCancel()).as("tickets created after cancelled_at (%s)", r.mode()).isZero();
        assertThat(r.countersMatch()).as("reservedCount == persisted RESERVED tickets == successful reserves (%s)", r.mode()).isTrue();
        assertThat(r.unexpectedErrors()).as("unexpected failures other than the refusal after cancellation (%s)", r.mode()).isZero();
    }

    /** BEFORE: row locks only. Measured and recorded; latency is not asserted because starvation is the known defect. */
    @Test
    void baselineWithoutTheGateIsMeasuredAndStaysCorrect() throws Exception {
        for (int round = 1; round <= 3; round++) {
            Result r = runScenario("off", 8, round);
            assertInvariants(r); // correctness never depended on the gate
        }
    }

    /** The TL candidate: every participant takes the exclusive gate. */
    @Test
    void exclusiveGateIsMeasured() throws Exception {
        for (int round = 1; round <= 3; round++) {
            Result r = runScenario("exclusive", 8, round);
            assertInvariants(r);
            assertThat(r.cancelCompleted()).isTrue();
        }
    }

    /** Selected design: shared gate for buyers, exclusive for lifecycle mutators. Engineering gates: median <= 2 s, max <= 5 s. */
    @Test
    void sharedGateCancelsUnderSustainedTrafficWithinTheEngineeringTargets() throws Exception {
        List<Long> latencies = new ArrayList<>();
        for (int round = 1; round <= 5; round++) {
            Result r = runScenario("shared", 8, round);
            assertInvariants(r);
            assertThat(r.cancelCompleted()).as("cancel completed while buyers kept running (round %d)", round).isTrue();
            latencies.add(r.cancelMillis());
            assertThat(r.cancelMillis()).as("max cancel latency round %d", round).isLessThanOrEqualTo(5_000);
        }
        Collections.sort(latencies);
        assertThat(latencies.get(latencies.size() / 2)).as("median cancel latency").isLessThanOrEqualTo(2_000);
    }

    /** More workers than Hikari connections (default 10): separates connection-pool pressure from lock admission. */
    @Test
    void sharedGateWithMoreWorkersThanConnectionsStillCancelsAndIsCorrect() throws Exception {
        for (int round = 1; round <= 3; round++) {
            Result r = runScenario("shared", 16, round);
            assertInvariants(r);
            assertThat(r.cancelCompleted()).isTrue();
            assertThat(r.cancelMillis()).as("max cancel latency (16 workers) round %d", round).isLessThanOrEqualTo(5_000);
        }
    }

    /** Cancelling event A must not stall buyers of event B (the gate is per event). */
    @Test
    void anotherEventKeepsSellingWhileTheFirstEventIsBeingCancelled() throws Exception {
        setMode("shared");
        UUID a = newEvent();
        UUID b = newEvent();
        TicketType typeA = newType(a);
        TicketType typeB = newType(b);
        ExecutorService pool = Executors.newFixedThreadPool(9);
        AtomicBoolean stop = new AtomicBoolean();
        AtomicLong salesA = new AtomicLong();
        AtomicLong salesB = new AtomicLong();
        List<Future<?>> workers = new ArrayList<>();
        for (int w = 0; w < 8; w++) {
            final boolean onA = w < 4;
            final int id = w;
            workers.add(pool.submit((Callable<Object>) () -> {
                int n = 0;
                while (!stop.get()) {
                    try {
                        reserve.reserveTickets(new ReserveTicketCommand("ab" + id + "-" + (n++) + "-" + UUID.randomUUID() + "@example.com",
                                (onA ? typeA : typeB).getTicketTypeId(), 1, "H", "h@example.com", null));
                        (onA ? salesA : salesB).incrementAndGet();
                    } catch (EventNotOpenException closed) {
                        if (onA) return null;
                    }
                }
                return null;
            }));
        }
        Thread.sleep(1500);
        long bBefore = salesB.get();
        long t0 = System.nanoTime();
        cancel(a, "independence");
        long cancelMillis = (System.nanoTime() - t0) / 1_000_000;
        Thread.sleep(500);
        long bAfter = salesB.get();
        stop.set(true);
        for (Future<?> f : workers) f.get(60, TimeUnit.SECONDS);
        pool.shutdownNow();
        System.out.println("GATE-METRICS {\"scenario\":\"independence\",\"cancelAMillis\":" + cancelMillis + ",\"salesBBeforeCancel\":" + bBefore
                + ",\"salesBDuringAndAfter\":" + (bAfter - bBefore) + "}");
        assertThat(bAfter - bBefore).as("event B kept selling while A was cancelled").isGreaterThan(0);
        assertThat(jdbc.queryForObject("SELECT status FROM events WHERE event_id=?", String.class, b)).isEqualTo("PUBLISHED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id=? AND created_at > (SELECT cancelled_at FROM events WHERE event_id=?)", Long.class, a, a)).isZero();
    }

    // ---------------------------------------------------------------- steady-state cost of each mode (no cancellation)

    /** Same workload, same fixed 4 s window for every mode, after a discarded warm-up: the throughput/latency price of the gate. */
    @Test
    void steadyStateThroughputAndLatencyByGateMode() throws Exception {
        for (String mode : List.of("off", "off", "exclusive", "shared", "off", "exclusive", "shared", "exclusive", "shared")) {
            // the first "off" is a discarded JIT/connection warm-up; the rest alternate to spread drift
            setMode(mode);
            UUID eventId = newEvent();
            TicketType type = newType(eventId);
            int workers = 8;
            ExecutorService pool = Executors.newFixedThreadPool(workers);
            AtomicBoolean stop = new AtomicBoolean();
            AtomicLong sales = new AtomicLong();
            List<List<Long>> lat = new ArrayList<>();
            List<Future<?>> fs = new ArrayList<>();
            for (int w = 0; w < workers; w++) {
                final int id = w;
                List<Long> mine = new ArrayList<>();
                lat.add(mine);
                fs.add(pool.submit(() -> {
                    int n = 0;
                    while (!stop.get()) {
                        long t0 = System.nanoTime();
                        reserve.reserveTickets(new ReserveTicketCommand("s" + id + "-" + (n++) + "-" + UUID.randomUUID() + "@example.com",
                                type.getTicketTypeId(), 1, "H", "h@example.com", null));
                        mine.add(System.nanoTime() - t0);
                        sales.incrementAndGet();
                    }
                    return null;
                }));
            }
            long t0 = System.nanoTime();
            Thread.sleep(4000);
            stop.set(true);
            for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);
            double seconds = (System.nanoTime() - t0) / 1_000_000_000.0;
            pool.shutdownNow();
            List<Long> all = new ArrayList<>();
            lat.forEach(all::addAll);
            Collections.sort(all);
            String json = String.format(java.util.Locale.ROOT, "{\"scenario\":\"steadyState\",\"mode\":\"%s\",\"workers\":%d,\"windowSeconds\":%.1f,\"sales\":%d,"
                    + "\"salesPerSecond\":%.1f,\"reservationP50Ms\":%.1f,\"reservationP95Ms\":%.1f}", mode, workers, seconds, sales.get(),
                    sales.get() / seconds, percentile(all, 0.50), percentile(all, 0.95));
            Files.createDirectories(RESULTS.getParent());
            Files.writeString(RESULTS, json + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            System.out.println("GATE-METRICS " + json);
            assertThat(sales.get()).isGreaterThan(50);
        }
    }

    // ---------------------------------------------------------------- cancellation versus every participating operation

    private void race(UUID eventId, int threads, java.util.function.IntConsumer operation) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads + 1);
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int id = i;
            fs.add(pool.submit(() -> {
                go.await();
                for (int k = 0; k < 6; k++) operation.accept(id * 100 + k);
                return null;
            }));
        }
        Future<?> canceller = pool.submit(() -> {
            go.await();
            Thread.sleep(40);
            cancel(eventId, "race with participants");
            return null;
        });
        go.countDown();
        canceller.get(30, TimeUnit.SECONDS);
        for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);
        pool.shutdownNow();
    }

    @Test
    void cancelRacingGuestIssuanceAdmitsNoGuestAfterTheCancellation() throws Exception {
        setMode("shared");
        for (int round = 0; round < 3; round++) {
            UUID eventId = newEvent();
            TicketType type = newType(eventId);
            race(eventId, 6, i -> {
                try {
                    invite.inviteGuests(new InviteGuestsUseCase.InviteGuestsCommand(eventId, type.getTicketTypeId(),
                            List.of(new InviteGuestsUseCase.Guest("G", "g" + i + "-" + UUID.randomUUID() + "@example.com")), ORG));
                } catch (EventNotOpenException closed) {
                    // refused after the cancellation: intended
                }
            });
            assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id=? AND created_at > (SELECT cancelled_at FROM events WHERE event_id=?)", Long.class, eventId, eventId)).isZero();
            assertThat(types.findByTicketTypeId(type.getTicketTypeId()).orElseThrow().getIssuedCount())
                    .isEqualTo(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id=? AND status='ISSUED'", Integer.class, eventId));
        }
    }

    @Test
    void cancelRacingTicketTypeCreationCreatesNoTypeAfterTheCancellation() throws Exception {
        setMode("shared");
        for (int round = 0; round < 3; round++) {
            UUID eventId = newEvent();
            race(eventId, 6, i -> {
                try {
                    newType(eventId);
                } catch (InvalidEventChangeException closed) {
                    // 409 after the cancellation: intended
                }
            });
            assertThat(jdbc.queryForObject("SELECT count(*) FROM ticket_types WHERE event_id=? AND created_at > (SELECT cancelled_at FROM events WHERE event_id=?)", Long.class, eventId, eventId)).isZero();
        }
    }

    @Test
    void cancelRacingPaymentInitiationStartsNoNewPaymentAfterTheCancellation() throws Exception {
        setMode("shared");
        for (int round = 0; round < 3; round++) {
            UUID eventId = newEvent();
            TicketType type = newType(eventId);
            List<UUID> reservations = new ArrayList<>();
            List<String> owners = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                String owner = "pay" + round + "-" + i + "@example.com";
                owners.add(owner);
                reservations.add(reserve.reserveTickets(new ReserveTicketCommand(owner, type.getTicketTypeId(), 1, "H", owner, null)).reservationId());
            }
            java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
            race(eventId, 6, i -> {
                int idx = next.getAndIncrement();
                if (idx >= reservations.size()) return;
                try {
                    pay.createPaymentRequest(new CreatePaymentRequestCommand(owners.get(idx), reservations.get(idx), "COMPLETED"));
                } catch (com.ticketing.catalog.domain.exception.ReservationNotPayableException closed) {
                    // refused after the cancellation: intended
                }
            });
            assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_requests p WHERE p.reservation_id IN "
                    + "(SELECT reservation_id FROM tickets WHERE event_id=?) AND p.created_at > (SELECT cancelled_at FROM events WHERE event_id=?)",
                    Long.class, eventId, eventId)).as("payments started after the cancellation committed").isZero();
        }
    }

    @Test
    void cancelRacingFulfilmentNeverIssuesAfterCancellationAndKeepsEveryCaptureAsAnObligation() throws Exception {
        setMode("shared");
        for (int round = 0; round < 3; round++) {
            UUID eventId = newEvent();
            TicketType type = newType(eventId);
            List<UUID> reservations = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                String owner = "ful" + round + "-" + i + "@example.com";
                UUID r = reserve.reserveTickets(new ReserveTicketCommand(owner, type.getTicketTypeId(), 1, "H", owner, null)).reservationId();
                payments.save(PaymentRequest.builder().paymentRequestId(UUID.randomUUID()).reservationId(r).amountCents(1000)
                        .status(PaymentStatus.COMPLETED).provider("MOCK").createdAt(Instant.now()).completedAt(Instant.now().minusSeconds(5)).build());
                reservations.add(r);
            }
            java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
            race(eventId, 6, i -> {
                int idx = next.getAndIncrement();
                if (idx < reservations.size()) confirm.confirmReservation(new ConfirmReservationCommand(reservations.get(idx)));
            });
            for (UUID r : reservations) confirm.confirmReservation(new ConfirmReservationCommand(r)); // recovery pass after the cancel
            assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE event_id=? AND status='ISSUED' AND issued_at > (SELECT cancelled_at FROM events WHERE event_id=?)", Long.class, eventId, eventId))
                    .as("tickets issued after the cancellation").isZero();
            for (UUID r : reservations) {
                String ticket = jdbc.queryForObject("SELECT status FROM tickets WHERE reservation_id=?", String.class, r);
                String payment = jdbc.queryForObject("SELECT status FROM payment_requests WHERE reservation_id=?", String.class, r);
                assertThat(ticket.equals("ISSUED") && payment.equals("COMPLETED") || ticket.equals("RESERVED") && payment.equals("REFUND_REQUIRED"))
                        .as("reservation %s must be fulfilled before the cancel or be a refund obligation (ticket=%s payment=%s)", r, ticket, payment).isTrue();
            }
        }
    }

    @Test
    void concurrentRepeatedCancellationsAllSucceedAndKeepOneSetOfMetadata() throws Exception {
        setMode("shared");
        UUID eventId = newEvent();
        newType(eventId);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            final int id = i;
            fs.add(pool.submit(() -> {
                go.await();
                cancel(eventId, "same cancel " + id);
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : fs) f.get(30, TimeUnit.SECONDS); // none may fail
        pool.shutdownNow();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM events WHERE event_id=? AND status='CANCELLED' AND cancelled_at IS NOT NULL AND cancel_reason LIKE 'same cancel %' AND cancelled_by='admin@example.com'", Long.class, eventId)).isEqualTo(1L);
    }

    @Test
    void aRolledBackTransactionReleasesTheAdmissionGate() throws Exception {
        setMode("shared");
        UUID eventId = newEvent();
        TransactionTemplate tx = new TransactionTemplate(tm);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> tx.execute(s -> {
            eventAdapter.lockForLifecycle(eventId); // exclusive gate + row lock
            throw new IllegalStateException("simulated failure after locking");
        }))).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE locktype='advisory' AND granted", Long.class)).isZero();
        long t0 = System.nanoTime();
        cancel(eventId, "after rollback"); // would block forever if the rolled-back transaction had kept the gate
        assertThat((System.nanoTime() - t0) / 1_000_000).isLessThan(2_000);
    }
}
