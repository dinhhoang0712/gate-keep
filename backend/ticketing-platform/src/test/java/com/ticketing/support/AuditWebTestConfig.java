package com.ticketing.support;

import com.ticketing.reporting.application.ReportExportAudit;
import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.web.AuditRefusals;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Audit collaborators for @WebMvcTest slices: a recording (sanitization-checking) port instead of the JDBC recorder. */
@TestConfiguration
public class AuditWebTestConfig {
    @Bean
    RecordingAuditPort recordingAuditPort() {
        return new RecordingAuditPort();
    }

    @Bean
    AuditRefusals auditRefusals(RecordingAuditPort port) {
        MeterRegistry meters = new SimpleMeterRegistry();
        return new AuditRefusals(port, meters);
    }

    @Bean
    ReportExportAudit reportExportAudit(RecordingAuditPort port) {
        return new ReportExportAudit((AuditPort) port);
    }
}
