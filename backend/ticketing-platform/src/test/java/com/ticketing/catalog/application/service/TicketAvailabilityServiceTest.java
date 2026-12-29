package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort;
import com.ticketing.catalog.application.port.TicketAvailability;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.shared.application.port.RefundClaimGuardPort;
import com.ticketing.shared.application.port.TicketUsagePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TicketAvailabilityServiceTest {

    private static final Instant NOW = Instant.parse("2030-01-01T10:00:00Z");
    @Mock EventRepositoryPort events;
    @Mock RefundClaimGuardPort claims;
    @Mock TicketUsagePort usage;
    @Mock ReservationPaymentGuardPort payments;
    private TicketAvailabilityService service;
    private final UUID eventId = UUID.randomUUID();
    private final UUID reservationId = UUID.randomUUID();
    private Event event;

    @BeforeEach
    void setUp() {
        service = new TicketAvailabilityService(events, claims, usage, payments, Clock.fixed(NOW, ZoneOffset.UTC));
        ReflectionTestUtils.setField(service, "maxTransfers", 2);
        ReflectionTestUtils.setField(service, "cutoffMinutes", 60L);
        event = Event.builder().eventId(eventId).status(EventStatus.PUBLISHED).startsAt(NOW.plusSeconds(86400)).build();
        lenient().when(events.findByEventId(eventId)).thenAnswer(i -> Optional.of(event));
        lenient().when(usage.usageEstablishable(any())).thenReturn(true);
        lenient().when(payments.paymentProvider(reservationId)).thenReturn(Optional.of("VNPAY"));
    }

    private Ticket ticket(TicketStatus s, int count) {
        return Ticket.builder().ticketId(UUID.randomUUID()).eventId(eventId).reservationId(reservationId)
                .status(s).transferCount(count).qrPayload("qr").source("PURCHASE").build();
    }

    private TicketAvailability of(Ticket t) { return service.availabilityOf(List.of(t)).get(t.getTicketId()); }

    @Test void issuedTicketIsFullyAvailableWithDeadlineAndRemaining() {
        TicketAvailability a = of(ticket(TicketStatus.ISSUED, 1));
        assertThat(a.canDisplayQr()).isTrue();
        assertThat(a.canTransfer()).isTrue();
        assertThat(a.canResend()).isTrue();
        assertThat(a.canVoid()).isTrue();
        assertThat(a.remainingTransfers()).isEqualTo(1);
        assertThat(a.transferDeadline()).isEqualTo(event.getStartsAt().minusSeconds(3600));
        assertThat(a.unavailableReasonCode()).isNull();
        assertThat(a.nonFinancial()).isFalse();
    }

    @Test void nonIssuedStatusesNeverDisplayQrOrAllowActions() {
        for (TicketStatus s : List.of(TicketStatus.RESERVED, TicketStatus.CANCELLED, TicketStatus.VOID,
                TicketStatus.REFUNDED, TicketStatus.TRANSFERRED)) {
            TicketAvailability a = of(ticket(s, 0));
            assertThat(a.canDisplayQr()).as(s.name()).isFalse();
            assertThat(a.canTransfer()).as(s.name()).isFalse();
            assertThat(a.canResend()).as(s.name()).isFalse();
            assertThat(a.canVoid()).as(s.name()).isFalse();
            assertThat(a.unavailableReasonCode()).as(s.name()).isNotNull();
        }
    }

    @Test void cancelledEventHidesQrBlocksTransferAndResendButAllowsAdminVoid() {
        event = Event.builder().eventId(eventId).status(EventStatus.CANCELLED).startsAt(NOW.plusSeconds(86400)).build();
        TicketAvailability a = of(ticket(TicketStatus.ISSUED, 0));
        assertThat(a.canDisplayQr()).isFalse();
        assertThat(a.canTransfer()).isFalse();
        assertThat(a.canResend()).isFalse();
        assertThat(a.canVoid()).isTrue();
        assertThat(a.unavailableReasonCode()).isEqualTo(TicketAvailability.EVENT_CANCELLED);
    }

    @Test void deadlineBoundaryIsStrict() {
        event = Event.builder().eventId(eventId).status(EventStatus.PUBLISHED).startsAt(NOW.plusSeconds(3600)).build();
        assertThat(of(ticket(TicketStatus.ISSUED, 0)).unavailableReasonCode()).isEqualTo(TicketAvailability.TRANSFER_CLOSED);
        event = Event.builder().eventId(eventId).status(EventStatus.PUBLISHED).startsAt(NOW.plusSeconds(3601)).build();
        assertThat(of(ticket(TicketStatus.ISSUED, 0)).canTransfer()).isTrue();
    }

    @Test void limitReachedBlocksTransferOnly() {
        TicketAvailability a = of(ticket(TicketStatus.ISSUED, 2));
        assertThat(a.canTransfer()).isFalse();
        assertThat(a.unavailableReasonCode()).isEqualTo(TicketAvailability.TRANSFER_LIMIT);
        assertThat(a.canDisplayQr()).isTrue();
        assertThat(a.remainingTransfers()).isZero();
    }

    @Test void activeRefundClaimProtectsTicket() {
        when(claims.hasActiveRefundClaim(reservationId)).thenReturn(true);
        TicketAvailability a = of(ticket(TicketStatus.ISSUED, 0));
        assertThat(a.financialProtection()).isTrue();
        assertThat(a.canTransfer()).isFalse();
        assertThat(a.canResend()).isFalse();
        assertThat(a.canVoid()).isFalse();
        assertThat(a.canDisplayQr()).isFalse();
        assertThat(a.unavailableReasonCode()).isEqualTo(TicketAvailability.REFUND_IN_PROGRESS);
    }

    @Test void acceptedAdmissionBlocksTransferAndVoid() {
        Ticket t = ticket(TicketStatus.ISSUED, 0);
        when(usage.hasAcceptedAdmission(t.getTicketId())).thenReturn(true);
        TicketAvailability a = of(t);
        assertThat(a.canTransfer()).isFalse();
        assertThat(a.canVoid()).isFalse();
        assertThat(a.unavailableReasonCode()).isEqualTo(TicketAvailability.ALREADY_USED);
    }

    @Test void unknownOfflineUsageIsNotTreatedAsUnused() {
        when(usage.usageEstablishable(any())).thenReturn(false);
        TicketAvailability a = of(ticket(TicketStatus.ISSUED, 0));
        assertThat(a.canTransfer()).isFalse();
        assertThat(a.canVoid()).isFalse();
        assertThat(a.unavailableReasonCode()).isEqualTo(TicketAvailability.USAGE_UNCERTAIN);
    }

    @Test void mockOrGuestTicketsAreNonFinancial() {
        when(payments.paymentProvider(reservationId)).thenReturn(Optional.of("MOCK"));
        assertThat(of(ticket(TicketStatus.ISSUED, 0)).nonFinancial()).isTrue();
        Ticket guest = ticket(TicketStatus.ISSUED, 0);
        guest.setSource("GUEST");
        assertThat(of(guest).nonFinancial()).isTrue();
    }
}
