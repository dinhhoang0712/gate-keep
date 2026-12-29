package com.ticketing.support;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.jdbc.JdbcConnectionDetails;
import org.springframework.boot.autoconfigure.kafka.KafkaConnectionDetails;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Fails the Spring test context at startup if its EFFECTIVE Kafka bootstrap servers or JDBC URL (as resolved by
 * Testcontainers service connections / dynamic properties, not just by property files) point at the shared
 * Development infrastructure. Incident BATCH-06 / F6-12: tests without a Kafka container used to publish their
 * outbox events to the Development broker, where the running Development backend consumed them.
 */
@Component
class TestInfrastructureIsolationGuard implements SmartInitializingSingleton {

    private final ObjectProvider<KafkaConnectionDetails> kafka;
    private final ObjectProvider<JdbcConnectionDetails> jdbc;
    private final Environment env;

    TestInfrastructureIsolationGuard(ObjectProvider<KafkaConnectionDetails> kafka,
                                     ObjectProvider<JdbcConnectionDetails> jdbc, Environment env) {
        this.kafka = kafka;
        this.jdbc = jdbc;
        this.env = env;
    }

    @Override
    public void afterSingletonsInstantiated() {
        List<String> endpoints = new ArrayList<>();
        KafkaConnectionDetails k = kafka.getIfAvailable();
        if (k != null) {
            endpoints.addAll(k.getBootstrapServers());
        } else {
            endpoints.add(env.getProperty("spring.kafka.bootstrap-servers"));
        }
        JdbcConnectionDetails j = jdbc.getIfAvailable();
        endpoints.add(j != null ? j.getJdbcUrl() : env.getProperty("spring.datasource.url"));
        String offender = InfrastructureIsolation.firstDevEndpoint(endpoints);
        if (offender != null) {
            throw new IllegalStateException("Test context resolves to shared Development infrastructure (" + offender
                    + "). Use Testcontainers (@ServiceConnection) or the inert default; refusing to start.");
        }
    }
}
