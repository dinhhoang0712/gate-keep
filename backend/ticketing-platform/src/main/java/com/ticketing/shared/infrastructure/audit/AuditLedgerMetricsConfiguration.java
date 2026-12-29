package com.ticketing.shared.infrastructure.audit;

import com.ticketing.shared.infrastructure.audit.relay.AuditLedgerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/** Ledger gauges are always on: with the relay disabled, a growing pending count is exactly the signal an operator needs. */
@Configuration
class AuditLedgerMetricsConfiguration {
    @Bean
    AuditLedgerMetrics auditLedgerMetrics(JdbcTemplate jdbc, MeterRegistry meters, @Value("${audit.relay.attempt-alert-threshold:10}") int threshold) {
        return new AuditLedgerMetrics(jdbc, meters, threshold);
    }
}
