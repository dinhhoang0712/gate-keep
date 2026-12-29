package com.ticketing.checkin.infrastructure.persistence;

import com.ticketing.support.AdmissionITSupport;
import com.ticketing.checkin.domain.model.CheckinOutcome;
import com.ticketing.checkin.domain.model.CheckinRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises the actual anti-replay mechanism against a real Postgres (Testcontainers) instead of
 * mocks: several concurrent "devices" submit an ACCEPTED attempt for the SAME ticket at the same
 * instant - exactly one must win, and the DB's partial unique index must be what decides that, not
 * any in-memory check (there is none - see {@code CheckinRecordRepositoryAdapter.tryInsertAccepted}).
 * This is the single highest-value test for the "chống dùng lại vé" requirement; a pure-Mockito
 * unit test cannot exercise this, since the guarantee IS the database constraint.
 * <p>
 * Not wired into the default {@code mvn test} run (needs Docker) - matches this codebase's
 * existing convention of keeping Testcontainers-based tests out of the default CI-safe path (see
 * {@code TestcontainersConfiguration}'s own doc, otherwise used only by the manual
 * {@code TestTicketingPlatformApplication} dev runner). Run on demand:
 * {@code mvn test -Dtest=CheckinRecordConcurrencyIT}.
 */
class CheckinRecordConcurrencyIT extends AdmissionITSupport {

    private long concurrentAccepts(com.ticketing.catalog.domain.model.Ticket ticket, int attempts) throws Exception {
        List<String> keys = IntStream.range(0, attempts).mapToObj(i -> globalKey()).collect(Collectors.toList());
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<CheckinRecord>> futures = keys.stream()
                .map(k -> pool.<CheckinRecord>submit(() -> { startGate.await(); return scan(k, ticket.getQrPayload()); }))
                .collect(Collectors.toList());
        startGate.countDown();
        long accepted = 0;
        for (Future<CheckinRecord> f : futures) {
            if (f.get(30, TimeUnit.SECONDS).getOutcome() == CheckinOutcome.ACCEPTED) {
                accepted++;
            }
        }
        pool.shutdown();
        return accepted;
    }

    @Test
    void exactlyOneConcurrentAcceptWinsForTheSameSingleUseTicket() throws Exception {
        var t = freshTicket(1);
        assertThat(concurrentAccepts(t, 8)).isEqualTo(1);
        assertThat(accepted(t.getTicketId())).isEqualTo(1);
    }

    @Test
    void aMultiEntryTicketAdmitsExactlyItsEntriesNoMoreUnderConcurrency() throws Exception {
        var t = freshTicket(3);
        assertThat(concurrentAccepts(t, 10)).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT entry_no FROM checkin_records WHERE ticket_id = ? AND outcome = 'ACCEPTED' ORDER BY entry_no",
                Integer.class, t.getTicketId())).containsExactly(1, 2, 3);
    }

    @Test
    void aVoidedTicketIsNeverAcceptedEvenIfTheCallerLookedBeforeItWasVoided() {
        var t = freshTicket(1);
        jdbc.update("INSERT INTO voided_tickets (ticket_id, reason, voided_at) VALUES (?, 'test', now())", t.getTicketId());
        assertThat(scan(globalKey(), t.getQrPayload()).getOutcome()).isEqualTo(CheckinOutcome.TICKET_VOIDED);
        assertThat(accepted(t.getTicketId())).isZero();
    }
}
