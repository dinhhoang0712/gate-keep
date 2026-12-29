package com.ticketing.catalog.application.service;

import com.ticketing.catalog.application.port.AdjustTicketTypeQuotaCommand;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.ReservationLockPort;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort;
import com.ticketing.catalog.application.port.TicketTypeRepositoryPort.TicketTypePreview;
import com.ticketing.catalog.domain.exception.InvalidEventChangeException;
import com.ticketing.catalog.domain.exception.InvalidEventInputException;
import com.ticketing.catalog.domain.exception.TicketTypeNotFoundException;
import com.ticketing.catalog.domain.exception.TicketTypeQuotaConflictException;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.support.RecordingAuditPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TicketTypeQuotaAdjustmentTest {

    @Mock private TicketTypeRepositoryPort types;
    @Mock private EventRepositoryPort events;
    @Mock private ReservationLockPort locks;

    private final RecordingAuditPort audit = new RecordingAuditPort();
    private final UUID eventId = UUID.randomUUID();
    private final UUID typeId = UUID.randomUUID();
    private TicketType type;
    private TicketTypeApplicationService service;

    @BeforeEach
    void setUp() {
        type = TicketType.builder().ticketTypeId(typeId).eventId(eventId).name("GA").quota(100).issuedCount(40).reservedCount(10).bundleSize(1).build();
        lenient().when(types.findPreviewByTicketTypeId(typeId)).thenReturn(Optional.of(new TicketTypePreview(eventId, 1)));
        lenient().when(types.findByTicketTypeIdForUpdate(typeId)).thenReturn(Optional.of(type));
        lenient().when(types.save(any(TicketType.class))).thenAnswer(i -> i.getArgument(0));
        withEvent(EventStatus.PUBLISHED, Instant.now().plusSeconds(3600));
        service = new TicketTypeApplicationService(types, events, Clock.systemUTC(), audit, locks);
    }

    private void withEvent(EventStatus status, Instant endsAt) {
        lenient().when(events.lockShared(eventId)).thenReturn(Optional.of(
                Event.builder().eventId(eventId).status(status).startsAt(endsAt.minusSeconds(60)).endsAt(endsAt).build()));
    }

    private AdjustTicketTypeQuotaCommand cmd(int quota, int expected, String reason) {
        return new AdjustTicketTypeQuotaCommand(eventId, typeId, quota, expected, reason);
    }

    @Test
    void increaseUpdatesQuotaAndAuditsBeforeAfterAndReason() {
        TicketType saved = service.adjustQuota(cmd(150, 100, "  mo them cho  "));

        assertThat(saved.getQuota()).isEqualTo(150);
        var fact = audit.only("TICKET_TYPE_QUOTA_CHANGED");
        assertThat(fact.before()).containsEntry("quota", 100);
        assertThat(fact.after()).containsEntry("quota", 150);
        assertThat(fact.metadata()).containsEntry("reason", "mo them cho");
    }

    @Test
    void decreaseToExactlyCommittedIsAllowed() {
        assertThat(service.adjustQuota(cmd(50, 100, null)).getQuota()).isEqualTo(50);
        assertThat(audit.only("TICKET_TYPE_QUOTA_CHANGED").metadata()).satisfiesAnyOf(m -> assertThat(m).isNull(), m -> assertThat(m).doesNotContainKey("reason"));
    }

    @Test
    void decreaseBelowIssuedPlusReservedIsRejected() {
        assertThatThrownBy(() -> service.adjustQuota(cmd(49, 100, null)))
                .isInstanceOfSatisfying(TicketTypeQuotaConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo(TicketTypeQuotaConflictException.QUOTA_BELOW_COMMITTED));
        verify(types, never()).save(any());
        assertThat(audit.facts).isEmpty();
    }

    @Test
    void staleExpectedQuotaIsRejected() {
        assertThatThrownBy(() -> service.adjustQuota(cmd(150, 90, null)))
                .isInstanceOfSatisfying(TicketTypeQuotaConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo(TicketTypeQuotaConflictException.QUOTA_CHANGED));
        verify(types, never()).save(any());
    }

    @Test
    void unchangedQuotaWritesNothingAndAuditsNothing() {
        service.adjustQuota(cmd(100, 100, null));
        verify(types, never()).save(any());
        assertThat(audit.facts).isEmpty();
    }

    @Test
    void invalidInputIsRejected() {
        assertThatThrownBy(() -> service.adjustQuota(cmd(0, 100, null))).isInstanceOf(InvalidEventInputException.class);
        assertThatThrownBy(() -> service.adjustQuota(cmd(150, 100, "x".repeat(251)))).isInstanceOf(InvalidEventInputException.class);
    }

    @Test
    void quotaSmallerThanBundleIsRejected() {
        type.setBundleSize(4);
        type.setIssuedCount(0);
        type.setReservedCount(0);
        assertThatThrownBy(() -> service.adjustQuota(cmd(3, 100, null))).isInstanceOf(InvalidEventInputException.class);
    }

    @Test
    void cancelledCompletedOrEndedEventIsRejected() {
        withEvent(EventStatus.CANCELLED, Instant.now().plusSeconds(3600));
        assertThatThrownBy(() -> service.adjustQuota(cmd(150, 100, null))).isInstanceOf(InvalidEventChangeException.class);
        withEvent(EventStatus.COMPLETED, Instant.now().plusSeconds(3600));
        assertThatThrownBy(() -> service.adjustQuota(cmd(150, 100, null))).isInstanceOf(InvalidEventChangeException.class);
        withEvent(EventStatus.PUBLISHED, Instant.now().minusSeconds(5));
        assertThatThrownBy(() -> service.adjustQuota(cmd(150, 100, null))).isInstanceOf(InvalidEventChangeException.class);
        verify(types, never()).save(any());
    }

    @Test
    void ticketTypeOfAnotherEventIsNotFound() {
        when(types.findPreviewByTicketTypeId(typeId)).thenReturn(Optional.of(new TicketTypePreview(UUID.randomUUID(), 1)));
        assertThatThrownBy(() -> service.adjustQuota(cmd(150, 100, null))).isInstanceOf(TicketTypeNotFoundException.class);
    }
}
