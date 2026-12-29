package com.ticketing.identity.audit;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnonymousDenialBudgetTest {
    private static class MovableClock extends Clock {
        final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-16T10:00:00Z"));

        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
    }

    private static AuditFact denial() {
        return AuditFact.of("LOGIN", "DENIED", AuditActor.unauthenticated(), "USER", null).reason("UNKNOWN_ACCOUNT").metadata("auth_method", "PASSWORD").build();
    }

    @Test
    void storesUpToTheBudgetThenCountsEveryExtraDenialAndRecordsOneAggregateWhenTheWindowCloses() {
        IdentityAuditRecorder recorder = mock(IdentityAuditRecorder.class);
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        MovableClock clock = new MovableClock();
        AnonymousDenialBudget budget = new AnonymousDenialBudget(recorder, meters, 3, 60, clock);

        for (int i = 0; i < 10; i++) {
            budget.recordDenied(denial());
        }
        verify(recorder, times(3)).recordDurably(any());
        assertThat(meters.get("audit_anonymous_denials_suppressed_total").tag("action", "LOGIN").counter().count()).isEqualTo(7.0);

        clock.now.set(clock.now.get().plusSeconds(61));
        budget.flush();
        ArgumentCaptor<AuditFact> captured = ArgumentCaptor.forClass(AuditFact.class);
        verify(recorder, times(4)).recordDurably(captured.capture());
        AuditFact aggregate = captured.getAllValues().get(3);
        assertThat(aggregate.reasonCode()).isEqualTo("ANONYMOUS_DENIAL_OVERFLOW");
        assertThat(aggregate.outcome()).isEqualTo("DENIED");
        assertThat(aggregate.actor().type()).isEqualTo("UNAUTHENTICATED");
        assertThat(aggregate.metadata()).containsEntry("suppressed_count", 7L).containsEntry("window_seconds", 60L);

        budget.flush();
        verify(recorder, times(4)).recordDurably(any()); // the aggregate is written once
        budget.recordDenied(denial());
        verify(recorder, times(5)).recordDurably(any()); // the new window starts with a fresh budget
    }

    @Test
    void windowsAreIndependentPerActionAndMandatoryActionsAreRefused() {
        IdentityAuditRecorder recorder = mock(IdentityAuditRecorder.class);
        AnonymousDenialBudget budget = new AnonymousDenialBudget(recorder, new SimpleMeterRegistry(), 1, 60, new MovableClock());
        budget.recordDenied(denial());
        budget.recordDenied(AuditFact.of("TOKEN_REFRESHED", "DENIED", AuditActor.unauthenticated(), "USER", null).reason("INVALID_REFRESH_TOKEN").build());
        verify(recorder, times(2)).recordDurably(any());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> budget.recordDenied(
                AuditFact.of("ROLE_CHANGED", "DENIED", AuditActor.unauthenticated(), "USER", null).build())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aFailingRecorderNeverMasksTheRefusalAndTheOverflowCountIsKeptForTheNextWindow() {
        IdentityAuditRecorder recorder = mock(IdentityAuditRecorder.class);
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        MovableClock clock = new MovableClock();
        AnonymousDenialBudget budget = new AnonymousDenialBudget(recorder, meters, 1, 60, clock);
        budget.recordDenied(denial());
        budget.recordDenied(denial());
        budget.recordDenied(denial()); // 2 suppressed

        when(recorder.recordDurably(any())).thenThrow(new IllegalStateException("db down"));
        clock.now.set(clock.now.get().plusSeconds(61));
        budget.flush(); // aggregate write fails, must not throw
        assertThat(meters.get("audit_source_write_failures_total").counter().count()).isEqualTo(1.0);

        org.mockito.Mockito.doReturn(UUID.randomUUID()).when(recorder).recordDurably(any());
        clock.now.set(clock.now.get().plusSeconds(61));
        budget.flush();
        ArgumentCaptor<AuditFact> captured = ArgumentCaptor.forClass(AuditFact.class);
        verify(recorder, times(3)).recordDurably(captured.capture());
        assertThat(captured.getAllValues().get(2).metadata()).containsEntry("suppressed_count", 2L);
    }
}
