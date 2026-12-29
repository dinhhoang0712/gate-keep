package com.ticketing.catalog.domain.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** R02-11 / F04-24: quota arithmetic never wraps around Integer.MAX_VALUE. */
class TicketTypeQuotaTest {

    @Test
    void R02_11_countsNearIntegerMaxDoNotLetAnOversizedRequestThrough() {
        TicketType t = TicketType.builder().quota(Integer.MAX_VALUE).issuedCount(Integer.MAX_VALUE - 5).reservedCount(3).build();
        assertThat(t.hasRemainingQuota(2)).isTrue();           // exactly fills the quota
        assertThat(t.hasRemainingQuota(3)).isFalse();          // one over
        assertThat(t.hasRemainingQuota(Integer.MAX_VALUE)).as("int addition would wrap negative and pass").isFalse();
    }

    @Test
    void R02_11_ordinaryQuotaStillBehaves() {
        TicketType t = TicketType.builder().quota(5).issuedCount(1).reservedCount(1).build();
        assertThat(t.hasRemainingQuota(3)).isTrue();
        assertThat(t.hasRemainingQuota(4)).isFalse();
    }
}
