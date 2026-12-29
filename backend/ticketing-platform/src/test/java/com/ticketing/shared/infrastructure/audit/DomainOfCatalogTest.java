package com.ticketing.shared.infrastructure.audit;

import com.ticketing.audit.contract.AuditCatalog;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The envelope domain the ticketing recorder writes must be the domain the approved catalog declares for that action. */
class DomainOfCatalogTest {
    @Test
    void everyTicketingCatalogActionIsStampedWithItsCatalogDomain() {
        AuditCatalog.defaultCatalog().all().values().stream().filter(e -> e.sourceService().equals("ticketing")).forEach(e ->
                assertThat(JdbcAuditRecorder.domainOf(e.action())).as(e.action()).isEqualTo(e.domain()));
    }
}
