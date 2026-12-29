package com.ticketing.audit.contract;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class HistoricalImportTest {
    @Test
    void eventIdIsDeterministicAndDistinguishesSourceTableAndRecord() {
        UUID a = HistoricalImport.eventId("identity-service", "admin_user_audit", 7L);
        assertThat(HistoricalImport.eventId("identity-service", "admin_user_audit", 7L)).isEqualTo(a);
        assertThat(HistoricalImport.eventId("identity-service", "admin_user_audit", 8L)).isNotEqualTo(a);
        assertThat(HistoricalImport.eventId("identity-service", "security_event", 7L)).isNotEqualTo(a);
        assertThat(HistoricalImport.eventId("ticketing-platform", "admin_user_audit", 7L)).isNotEqualTo(a);
    }

    @Test
    void manifestIsStableRegardlessOfInsertionOrderAndComparesEligibleIds() {
        UUID x = UUID.fromString("00000000-0000-3000-8000-000000000001");
        UUID y = UUID.fromString("00000000-0000-3000-8000-000000000002");
        var m1 = new HistoricalImport.Manifest("identity-service", "dry-run").parameter("timezone", "UTC");
        m1.count("t", "scanned"); m1.eligible("t", x); m1.eligible("t", y);
        var m2 = new HistoricalImport.Manifest("identity-service", "dry-run").parameter("timezone", "UTC");
        m2.count("t", "scanned"); m2.eligible("t", y); m2.eligible("t", x);
        assertThat(m1.toJson()).isEqualTo(m2.toJson());
        assertThat(m1.get("t", "eligible")).isEqualTo(2);
        var m3 = new HistoricalImport.Manifest("identity-service", "dry-run").parameter("timezone", "UTC");
        m3.count("t", "scanned"); m3.eligible("t", x);
        assertThat(m3.toJson()).isNotEqualTo(m1.toJson());
        assertThat(m1.toJson()).contains("\"importer\":\"HISTORICAL_V1\"").contains("eligibleEventIdsSha256");
    }
}
