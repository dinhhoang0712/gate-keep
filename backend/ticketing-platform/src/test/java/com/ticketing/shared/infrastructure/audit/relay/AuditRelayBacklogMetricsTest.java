package com.ticketing.shared.infrastructure.audit.relay;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

import java.sql.ResultSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/**
 * WP12-09 closure: regression for the relay backlog gauges. The sampler object is local to {@code register}; with a weak reference the
 * gauges turned NaN after a GC (found in the isolated deployment run). Values must stay finite after GC and follow the backlog.
 */
class AuditRelayBacklogMetricsTest {
    private final AtomicLong backlog = new AtomicLong(0);
    private final AtomicReference<Double> age = new AtomicReference<>(0.0);

    private JdbcTemplate jdbc() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doAnswer(inv -> {
            ResultSet rs = mock(ResultSet.class);
            org.mockito.Mockito.when(rs.getLong(1)).thenReturn(backlog.get());
            org.mockito.Mockito.when(rs.getDouble(2)).thenReturn(age.get());
            inv.<RowCallbackHandler>getArgument(1).processRow(rs);
            return null;
        }).when(jdbc).query(anyString(), org.mockito.ArgumentMatchers.<RowCallbackHandler>any());
        return jdbc;
    }

    private static double value(MeterRegistry r, String name) {
        return r.get(name).gauge().value();
    }

    @Test
    void gaugesStayFiniteAfterGarbageCollectionAndFollowTheBacklog() throws Exception {
        MeterRegistry meters = new SimpleMeterRegistry();
        AuditRelayBacklogMetrics.register(jdbc(), meters, 0);
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(50);
        }
        assertThat(value(meters, "audit_relay_backlog_events")).isFinite().isEqualTo(0.0);
        assertThat(value(meters, "audit_relay_oldest_unpublished_age_seconds")).isFinite().isEqualTo(0.0);

        backlog.set(7);
        age.set(42.5);
        System.gc();
        assertThat(value(meters, "audit_relay_backlog_events")).isFinite().isEqualTo(7.0);
        assertThat(value(meters, "audit_relay_oldest_unpublished_age_seconds")).isFinite().isEqualTo(42.5);

        backlog.set(0);
        age.set(0.0);
        assertThat(value(meters, "audit_relay_backlog_events")).isEqualTo(0.0);
    }

    @Test
    void sampleIsCachedWithinTheCacheWindow() throws Exception {
        MeterRegistry meters = new SimpleMeterRegistry();
        AuditRelayBacklogMetrics.register(jdbc(), meters, 60_000);
        backlog.set(3);
        assertThat(value(meters, "audit_relay_backlog_events")).isEqualTo(3.0);
        backlog.set(9);
        assertThat(value(meters, "audit_relay_backlog_events")).isEqualTo(3.0);
    }

    @Test
    void unreadableDatabaseReportsMinusOneNotNaN() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("down")).when(jdbc).query(anyString(), org.mockito.ArgumentMatchers.<RowCallbackHandler>any());
        MeterRegistry meters = new SimpleMeterRegistry();
        AuditRelayBacklogMetrics.register(jdbc, meters, 0);
        System.gc();
        assertThat(value(meters, "audit_relay_backlog_events")).isEqualTo(-1.0);
        assertThat(value(meters, "audit_relay_oldest_unpublished_age_seconds")).isEqualTo(-1.0);
    }
}
