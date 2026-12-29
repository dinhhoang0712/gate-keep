package com.ticketing.payment.infrastructure.persistence;

import com.ticketing.catalog.application.port.CancelReservationCommand;
import com.ticketing.catalog.application.port.QrPayloadSignerPort;
import com.ticketing.catalog.application.service.CancelReservationApplicationService;
import com.ticketing.catalog.application.service.ConfirmReservationApplicationService;
import com.ticketing.catalog.application.service.RefundReservationApplicationService;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.catalog.infrastructure.messaging.PaymentEventListener;
import com.ticketing.catalog.infrastructure.messaging.dto.PaymentCompletedEvent;
import com.ticketing.catalog.infrastructure.messaging.dto.PaymentRefundedEvent;
import com.ticketing.catalog.infrastructure.persistence.CouponRepositoryAdapter;
import com.ticketing.catalog.infrastructure.persistence.TicketRepositoryAdapter;
import com.ticketing.catalog.infrastructure.persistence.TicketTypeRepositoryAdapter;
import com.ticketing.payment.application.port.OnlinePaymentPort;
import com.ticketing.payment.application.port.ReservationPricingPort;
import com.ticketing.payment.application.service.OnlinePaymentApplicationService;
import com.ticketing.payment.application.service.PaymentRefundApplicationService;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.payment.infrastructure.catalog.ReservationPaymentGuardAdapter;
import com.ticketing.shared.infrastructure.persistence.OutboxEventPublisherAdapter;
import com.ticketing.shared.application.port.TicketUsagePort;
import com.ticketing.shared.infrastructure.persistence.SpringDataOutboxEventJpaRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Exercises the real H2 transaction boundary around payment CAS and outbox publication. */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({PaymentRequestRepositoryAdapter.class, OnlinePaymentApplicationService.class,
        OutboxEventPublisherAdapter.class, PaymentSyncTestConfiguration.class, ReservationPaymentGuardAdapter.class,
        TicketRepositoryAdapter.class, com.ticketing.catalog.infrastructure.persistence.EventRepositoryAdapter.class, TicketTypeRepositoryAdapter.class, CouponRepositoryAdapter.class,
        CancelReservationApplicationService.class, ConfirmReservationApplicationService.class,
        RefundReservationApplicationService.class, PaymentEventListener.class})
@TestPropertySource(properties = "ticketing.payment.provider=vnpay")
class PaymentSyncTransactionIntegrationTest {
    @MockBean
    private PaymentRefundApplicationService refunds;

    @MockBean
    private TicketUsagePort ticketUsage;

    /** The PostgreSQL-specific JDBC adapters are exercised by the Testcontainers suites, not this H2 slice. */
    @MockBean
    private com.ticketing.payment.application.port.FinancialCasePort financialCases;

    @MockBean
    private com.ticketing.payment.application.port.ProviderEventPort providerEvents;

    private static final String BUYER = "vt048-transaction@example.test";

    @Autowired
    private SpringDataPaymentRequestJpaRepository payments;

    @Autowired
    private OnlinePaymentApplicationService service;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SpringDataOutboxEventJpaRepository outboxRows;

    @Autowired
    private TicketRepositoryAdapter tickets;

    @Autowired
    private TicketTypeRepositoryAdapter ticketTypes;

    @Autowired
    private CancelReservationApplicationService cancellation;

    @Autowired
    private PaymentEventListener paymentEvents;

    @MockBean
    private QrPayloadSignerPort signer;

    @MockBean
    private OnlinePaymentPort provider;

    @SpyBean
    private OutboxEventPublisherAdapter outbox;

    @MockBean
    private ReservationPricingPort reservations;

    @Test
    void outboxFailureRollsBackThenASecondSyncSettlesExactlyOnce() {
        SeededPayment payment = seedPayment("vt048-rollback-" + UUID.randomUUID());
        AtomicInteger publishAttempts = new AtomicInteger();
        when(provider.query(any())).thenReturn(successfulTransaction(payment.amountCents()));
        when(reservations.isStillHeld(payment.reservationId())).thenReturn(true);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            outboxRows.flush(); // execute the INSERT before simulating failure after the write
            if (publishAttempts.incrementAndGet() == 1) {
                throw new DataAccessResourceFailureException("outbox insert unavailable");
            }
            return null;
        }).when(outbox).publish(anyString(), eq("payment-completed"), eq("payment-completed"), any());

        assertThatThrownBy(() -> service.sync(payment.txnRef(), BUYER))
                .isInstanceOf(DataAccessResourceFailureException.class)
                .hasMessageContaining("outbox insert unavailable");

        PaymentRequestEntity stored = findPayment(payment.paymentRequestId());
        assertThat(stored.getStatus()).isEqualTo("PENDING");
        assertThat(stored.getCompletedAt()).isNull();
        assertThat(countOutboxRows(payment.paymentRequestId())).isZero();
        verify(outbox, times(1)).publish(anyString(), eq("payment-completed"), eq("payment-completed"), any());

        assertThat(service.sync(payment.txnRef(), BUYER).getStatus()).isEqualTo(PaymentStatus.COMPLETED);

        PaymentRequestEntity recovered = findPayment(payment.paymentRequestId());
        assertThat(recovered.getStatus()).isEqualTo("COMPLETED");
        assertThat(countOutboxRows(payment.paymentRequestId())).isEqualTo(1);
        verify(provider, times(2)).query(any());
        verify(outbox, times(2)).publish(anyString(), eq("payment-completed"), eq("payment-completed"), any());
    }

    @Test
    void concurrentSyncCallsForOnePaymentPublishOneEventAndKeepOneTerminalState() throws Exception {
        SeededPayment payment = seedPayment("vt048-race-" + UUID.randomUUID());
        CyclicBarrier bothQueriesReadPending = new CyclicBarrier(2);
        when(provider.query(any())).thenAnswer(invocation -> {
            bothQueriesReadPending.await(5, TimeUnit.SECONDS);
            return successfulTransaction(payment.amountCents());
        });
        when(reservations.isStillHeld(payment.reservationId())).thenReturn(true);

        ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            Future<PaymentStatus> first = callers.submit(() -> service.sync(payment.txnRef(), BUYER).getStatus());
            Future<PaymentStatus> second = callers.submit(() -> service.sync(payment.txnRef(), BUYER).getStatus());

            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(PaymentStatus.COMPLETED);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(PaymentStatus.COMPLETED);
        } finally {
            callers.shutdownNow();
            assertThat(callers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        PaymentRequestEntity stored = findPayment(payment.paymentRequestId());
        assertThat(stored.getStatus()).isEqualTo("COMPLETED");
        assertThat(stored.getProviderTxnNo()).isEqualTo("vnp-vt048");
        assertThat(countOutboxRows(payment.paymentRequestId())).isEqualTo(1);
        verify(provider, times(2)).query(any());
        verify(outbox, times(1)).publish(anyString(), eq("payment-completed"), eq("payment-completed"), any());
    }

    @Test
    void failedPaymentAcceptsOneLateSuccessForRefundWithoutPublishingCompletion() {
        SeededPayment payment = seedPayment("late-ipn-" + UUID.randomUUID());
        setStatus(payment, PaymentStatus.FAILED);
        acceptSuccessfulIpn(payment);

        assertThat(service.handleIpn(Map.of())).containsEntry("RspCode", "00");
        assertThat(service.handleIpn(Map.of())).containsEntry("RspCode", "02");

        PaymentRequestEntity stored = findPayment(payment.paymentRequestId());
        assertThat(stored.getStatus()).isEqualTo("REFUND_REQUIRED");
        assertThat(stored.getProviderTxnNo()).isEqualTo("vnp-late");
        assertThat(countOutboxRows(payment.paymentRequestId())).isZero();
    }

    @Test
    void expiredReservationStaysHeldFromPendingPaymentThroughCompletion() {
        SeededPayment payment = seedPayment("expiry-race-" + UUID.randomUUID());
        Ticket ticket = seedExpiredTicket(payment);
        acceptSuccessfulIpn(payment);
        when(reservations.isStillHeld(payment.reservationId())).thenAnswer(ignored -> tickets.hasReservedTickets(payment.reservationId()));
        doAnswer(ignored -> {
            tickets.lockReservation(payment.reservationId());
            return null;
        }).when(reservations).lockReservation(payment.reservationId());
        var expire = new CancelReservationCommand(payment.reservationId(), "reservation expired");

        cancellation.cancelReservation(expire);
        assertThat(service.handleIpn(Map.of())).containsEntry("RspCode", "00");
        cancellation.cancelReservation(expire);

        assertThat(findPayment(payment.paymentRequestId()).getStatus()).isEqualTo("COMPLETED");
        assertThat(tickets.findByTicketId(ticket.getTicketId()).orElseThrow().getStatus()).isEqualTo(TicketStatus.RESERVED);
        assertThat(ticketTypes.findByTicketTypeId(ticket.getTicketTypeId()).orElseThrow().getReservedCount()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void refundPreventsIssuanceRegardlessOfEventOrder(boolean refundArrivesFirst) {
        SeededPayment payment = seedPayment("refund-first-" + UUID.randomUUID());
        Ticket ticket = seedExpiredTicket(payment);
        setStatus(payment, PaymentStatus.REFUNDED);

        var refunded = new PaymentRefundedEvent(UUID.randomUUID(), payment.paymentRequestId(), payment.reservationId());
        var completed = new PaymentCompletedEvent(UUID.randomUUID(), payment.paymentRequestId(), payment.reservationId());
        if (refundArrivesFirst) {
            paymentEvents.onPaymentRefunded(refunded);
            paymentEvents.onPaymentCompleted(completed);
        } else {
            paymentEvents.onPaymentCompleted(completed);
            assertThat(tickets.findByTicketId(ticket.getTicketId()).orElseThrow().getStatus()).isEqualTo(TicketStatus.RESERVED);
            paymentEvents.onPaymentRefunded(refunded);
        }

        assertThat(tickets.findByTicketId(ticket.getTicketId()).orElseThrow().getStatus()).isEqualTo(TicketStatus.CANCELLED);
        var ticketType = ticketTypes.findByTicketTypeId(ticket.getTicketTypeId()).orElseThrow();
        assertThat(ticketType.getReservedCount()).isZero();
        assertThat(ticketType.getIssuedCount()).isZero();
        verifyNoInteractions(signer);
    }

    private void acceptSuccessfulIpn(SeededPayment payment) {
        var callback = new OnlinePaymentPort.ProviderCallback(payment.txnRef(), payment.amountCents(),
                true, "vnp-late", "20261110120000", "00", "00");
        when(provider.verifyCallback(Map.of())).thenReturn(Optional.of(callback));
    }

    private void setStatus(SeededPayment payment, PaymentStatus status) {
        inTransaction(() -> {
            var row = payments.findByPaymentRequestId(payment.paymentRequestId()).orElseThrow();
            row.setStatus(status.name());
            return null;
        });
    }

    private Ticket seedExpiredTicket(SeededPayment payment) {
        Instant now = Instant.now();
        UUID ticketTypeId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        return inTransaction(() -> {
            ticketTypes.save(TicketType.builder().ticketTypeId(ticketTypeId).eventId(eventId).name("Test")
                    .quota(2).reservedCount(1).validFrom(now).validUntil(now.plusSeconds(3600)).createdAt(now)
                    .build());
            return tickets.save(Ticket.builder().ticketId(UUID.randomUUID()).ticketTypeId(ticketTypeId).eventId(eventId)
                    .reservationId(payment.reservationId()).status(TicketStatus.RESERVED)
                    .reservationExpiresAt(now.minusSeconds(10)).validFrom(now).validUntil(now.plusSeconds(3600)).createdAt(now)
                    .build());
        });
    }

    private SeededPayment seedPayment(String txnRef) {
        UUID paymentRequestId = UUID.randomUUID();
        UUID reservationId = UUID.randomUUID();
        long amountCents = 5_000_000L;
        inTransaction(() -> payments.saveAndFlush(PaymentRequestEntity.builder()
                .paymentRequestId(paymentRequestId)
                .reservationId(reservationId)
                .amountCents(amountCents)
                .status("PENDING")
                .createdAt(Instant.now())
                .provider("VNPAY")
                .txnRef(txnRef)
                .providerCreatedAt("20260101070000")
                .build()));
        return new SeededPayment(paymentRequestId, reservationId, amountCents, txnRef);
    }

    private PaymentRequestEntity findPayment(UUID paymentRequestId) {
        return inTransaction(() -> {
            entityManager.clear();
            return payments.findByPaymentRequestId(paymentRequestId).orElseThrow();
        });
    }

    private int countOutboxRows(UUID paymentRequestId) {
        return inTransaction(() -> jdbc.queryForObject(
                "select count(*) from outbox_events where aggregate_id = ?", Integer.class, paymentRequestId.toString()));
    }

    private <T> T inTransaction(java.util.function.Supplier<T> work) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return tx.execute(status -> work.get());
    }

    private static OnlinePaymentPort.ProviderTransaction successfulTransaction(long amountCents) {
        return new OnlinePaymentPort.ProviderTransaction(OnlinePaymentPort.TransactionState.SUCCESS,
                amountCents, "vnp-vt048", "20261110120000", "OK");
    }

    private record SeededPayment(UUID paymentRequestId, UUID reservationId, long amountCents, String txnRef) {
    }

}
