package com.ticketing.shared.web.ratelimit;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TrustedProxyTest {

    private final TrustedProxy proxy = new TrustedProxy("frontend", host -> new String[]{"172.18.0.9"});

    @Test
    void theProxyNamesTheClient() {
        assertThat(proxy.clientIp("172.18.0.9", "203.0.113.7")).isEqualTo("203.0.113.7");
        assertThat(proxy.clientIp("172.18.0.9", "10.0.0.1, 203.0.113.7")).isEqualTo("203.0.113.7");
    }

    @Test
    void anyOtherCallerCannotChooseItsOwnBucket() {
        assertThat(proxy.clientIp("172.18.0.1", "203.0.113.7")).isEqualTo("172.18.0.1");
    }

    @Test
    void withoutAConfiguredProxyTheHeaderIsIgnored() {
        assertThat(new TrustedProxy("").clientIp("172.18.0.9", "203.0.113.7")).isEqualTo("172.18.0.9");
    }
}
