package com.ticketing.catalog.infrastructure.scheduling;

import com.ticketing.catalog.application.port.ConfirmReservationUseCase;
import com.ticketing.catalog.application.port.RefundReservationUseCase;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort;
import com.ticketing.catalog.application.port.ReservationPaymentGuardPort.HoldCandidate;
import com.ticketing.catalog.application.service.ReservationExpiryService;
import com.ticketing.catalog.application.service.ReservationExpiryService.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExpireReservationsJobTest {

    @Mock
    private ReservationExpiryService expiry;
    @Mock
    private ReservationPaymentGuardPort payments;
    @Mock
    private ConfirmReservationUseCase confirm;
    @Mock
    private RefundReservationUseCase refund;

    @Test
    void releasesEachCandidateInItsOwnTransactionAndOneFailureDoesNotStopTheSweep() {
        UUID broken = UUID.randomUUID();
        UUID healthy = UUID.randomUUID();
        when(expiry.candidates(0, 50)).thenReturn(List.of(new HoldCandidate(broken, 1), new HoldCandidate(healthy, 2)));
        when(expiry.releaseIfEligible(broken)).thenThrow(new IllegalStateException("boom"));
        when(expiry.releaseIfEligible(healthy)).thenReturn(Result.RELEASED);

        new ExpireReservationsJob(expiry, payments, confirm, refund).expireStaleReservations();

        verify(expiry).releaseIfEligible(broken);
        verify(expiry, times(1)).releaseIfEligible(healthy);
    }

    @Test
    void pagesByAnchorSoProtectedHoldsAtTheFrontCannotStarveLaterOnes() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        var job = new ExpireReservationsJob(expiry, payments, confirm, refund);
        org.springframework.test.util.ReflectionTestUtils.setField(job, "batchSize", 1);
        when(expiry.candidates(0, 1)).thenReturn(List.of(new HoldCandidate(a, 10)));
        when(expiry.candidates(10, 1)).thenReturn(List.of(new HoldCandidate(b, 20)));
        when(expiry.candidates(20, 1)).thenReturn(List.of());
        when(expiry.releaseIfEligible(a)).thenReturn(Result.SKIPPED_PROTECTED);
        when(expiry.releaseIfEligible(b)).thenReturn(Result.RELEASED);

        job.expireStaleReservations();

        verify(expiry).releaseIfEligible(b);
    }

    @Test
    void anEmptySweepDoesNothing() {
        when(expiry.candidates(0, 50)).thenReturn(List.of());
        new ExpireReservationsJob(expiry, payments, confirm, refund).expireStaleReservations();
        verify(expiry, never()).releaseIfEligible(org.mockito.ArgumentMatchers.any());
    }
}
