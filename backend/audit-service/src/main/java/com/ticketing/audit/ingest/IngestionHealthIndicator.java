package com.ticketing.audit.ingest;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.actuate.health.AbstractHealthIndicator;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Readiness contributor {@code ingest}: DOWN when the consumer loop has not polled for 90 seconds (the loop polls continuously, even while a
 * partition is paused by back-off), so a wedged or killed consumer thread takes the instance out of rotation instead of silently lagging.
 * The lag itself is a metric ({@code audit_ingest_consumer_lag_records}), not a readiness condition: a backlog is not a reason to stop serving queries.
 */
@Component("ingest")
@ConditionalOnProperty(name = "audit.ingest.enabled", havingValue = "true")
class IngestionHealthIndicator extends AbstractHealthIndicator {
    private static final double MAX_SECONDS_SINCE_POLL = 90;
    private final MeterRegistry meters;

    IngestionHealthIndicator(MeterRegistry meters) {
        this.meters = meters;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        var gauge = meters.find("audit_ingest_consumer_seconds_since_poll").gauge();
        if (gauge == null) {
            builder.unknown(); // the consumer has not started yet
        } else if (gauge.value() > MAX_SECONDS_SINCE_POLL) {
            builder.down();
        } else {
            builder.up();
        }
    }
}
