package com.ticketing.support;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InfrastructureIsolationTest {

    @Test void developmentEndpointsAreRejected() {
        assertThat(InfrastructureIsolation.firstDevEndpoint(List.of("localhost:9092"))).isEqualTo("localhost:9092");
        assertThat(InfrastructureIsolation.firstDevEndpoint(List.of("jdbc:postgresql://localhost:5437/ticketing_platform"))).isNotNull();
        assertThat(InfrastructureIsolation.firstDevEndpoint(List.of("jdbc:postgresql://127.0.0.1:5436/identity_service?x=1"))).isNotNull();
        assertThat(InfrastructureIsolation.firstDevEndpoint(List.of("a:1,localhost:9092"))).isEqualTo("localhost:9092");
    }

    @Test void isolatedEndpointsAreAccepted() {
        assertThat(InfrastructureIsolation.firstDevEndpoint(List.of("localhost:1"))).isNull();
        assertThat(InfrastructureIsolation.firstDevEndpoint(List.of("localhost:55123"))).isNull();
        assertThat(InfrastructureIsolation.firstDevEndpoint(List.of("jdbc:postgresql://localhost:55432/test"))).isNull();
        assertThat(InfrastructureIsolation.firstDevEndpoint(List.of("jdbc:h2:mem:ticketing_platform;MODE=PostgreSQL"))).isNull();
        assertThat(InfrastructureIsolation.firstDevEndpoint(Arrays.asList((String) null))).isNull();
    }
}
