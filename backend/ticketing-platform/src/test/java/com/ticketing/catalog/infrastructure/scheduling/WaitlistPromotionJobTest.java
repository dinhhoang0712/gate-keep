package com.ticketing.catalog.infrastructure.scheduling;

import com.ticketing.catalog.application.service.WaitlistPromotionService;
import com.ticketing.catalog.domain.exception.TicketTypeSoldOutException;
import com.ticketing.catalog.domain.exception.TooManyActiveReservationsException;
import com.ticketing.catalog.domain.model.WaitlistEntry;
import com.ticketing.catalog.domain.model.WaitlistStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

/** INT-06 / F04-10: a temporary refusal keeps the waiting place; only a permanent one drops the entry. */
@ExtendWith(MockitoExtension.class)
class WaitlistPromotionJobTest {

    @Mock
    private WaitlistPromotionService promotion;
    @InjectMocks
    private WaitlistPromotionJob job;

    private final UUID typeId = UUID.randomUUID();

    private WaitlistEntry entry() {
        return WaitlistEntry.builder().entryId(UUID.randomUUID()).ticketTypeId(typeId).ownerEmail("b@x.com").holderName("B")
                .holderEmail("b@x.com").quantity(2).status(WaitlistStatus.WAITING).build();
    }

    private WaitlistEntry runWith(RuntimeException refusal) {
        WaitlistEntry waiting = entry();
        when(promotion.ticketTypesWithWaiting()).thenReturn(List.of(typeId));
        when(promotion.waiting(typeId)).thenReturn(List.of(waiting));
        doThrow(refusal).when(promotion).promote(waiting.getEntryId());
        job.run();
        return waiting;
    }

    @Test
    void INT_06_anAccountAtItsHoldCapKeepsItsPlaceInLine() {
        WaitlistEntry waiting = runWith(new TooManyActiveReservationsException(10));
        verify(promotion, never()).giveUp(any(), anyString());
        verify(promotion).promote(waiting.getEntryId());
    }

    @Test
    void INT_06_noRoomYetKeepsTheEntry() {
        WaitlistEntry soldOut = runWith(new TicketTypeSoldOutException(typeId, 2, 0));
        verify(promotion, never()).giveUp(any(), anyString());
        verify(promotion).promote(soldOut.getEntryId());
    }

    @Test
    void INT_06_aLockTimeoutIsRetriedNextRunNotDropped() {
        runWith(new CannotAcquireLockException("lock timeout"));
        verify(promotion, never()).giveUp(any(), anyString());
    }

    @Test
    void INT_06_anEntryThatCanNeverBeServedIsDroppedWithItsReason() {
        WaitlistEntry waiting = runWith(new IllegalStateException("event closed"));
        verify(promotion).giveUp(waiting.getEntryId(), "event closed");
    }
}
