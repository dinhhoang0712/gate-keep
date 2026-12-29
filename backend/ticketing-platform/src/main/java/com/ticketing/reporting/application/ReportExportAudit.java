package com.ticketing.reporting.application;

import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * AE-RPT-001: records that a CSV export was authorised, BEFORE any row is streamed (a mandatory event: no data leaves without its record, and if
 * the record cannot be written the export is refused). Deliberately not transactional: it is called from the controller, after the access check and
 * before the streaming response, and writes its own short transaction. Only metadata is recorded (which report, for which event, by whom) - never
 * a row, a header, a file name or a count of personal data.
 */
@Service
@RequiredArgsConstructor
public class ReportExportAudit {
    private final AuditPort audit;

    public void recordExport(UUID eventId, String reportKind) {
        audit.recordDurably(AuditFact.success("REPORT_EXPORTED", audit.currentActor(), "REPORT_EXPORT", eventId).scope(eventId)
                .metadata("report_kind", reportKind, "format", "CSV").build());
    }
}
