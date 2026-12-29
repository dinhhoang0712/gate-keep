package com.ticketing.shared.web;

import com.ticketing.audit.contract.AuditCatalog;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Every action the central 403 auditor can emit must be an approved ticketing-platform catalog action that allows DENIED, with the same resource type. */
class AccessDeniedAuditorCatalogTest {
    @Test
    void everyRoutedActionIsACatalogDeniedOutcomeForTheRightResourceType() {
        AuditCatalog catalog = AuditCatalog.defaultCatalog();
        AccessDeniedAuditor.routedActions().forEach((action, type) -> {
            assertThat(catalog.violation(action, "DENIED", "ticketing-platform")).as(action).isNull();
            assertThat(catalog.entry(action).resourceType()).as(action).isEqualTo(type);
        });
        assertThat(AccessDeniedAuditor.routedActions()).hasSize(15);
    }
}
