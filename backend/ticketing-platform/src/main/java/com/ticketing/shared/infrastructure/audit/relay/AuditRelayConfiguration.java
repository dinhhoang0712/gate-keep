package com.ticketing.shared.infrastructure.audit.relay;

import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;

import java.net.InetAddress;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

/**
 * The relay is OFF unless {@code audit.relay.enabled=true}. Recording to the ledger is always on; publication is enabled per environment
 * only after the topic is provisioned and its consumer exists (WP12-09). It uses its own producer (acks=all, idempotent, bounded
 * delivery timeout) so the existing outbox producer's settings are untouched.
 */
@Configuration
@ConditionalOnProperty(name = "audit.relay.enabled", havingValue = "true")
public class AuditRelayConfiguration {
    private final String worker = host() + "-" + UUID.randomUUID().toString().substring(0, 8);
    private AuditRelay relay;

    @Bean
    AuditEventSender auditEventSender(KafkaProperties kafkaProperties, @Value("${audit.relay.send-timeout-ms:30000}") long sendTimeoutMs) {
        Map<String, Object> props = kafkaProperties.buildProducerProperties(null);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, (int) sendTimeoutMs);
        props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, (int) Math.min(sendTimeoutMs, 15000));
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, (int) Math.min(sendTimeoutMs, 10000));
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, org.apache.kafka.common.serialization.StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, org.apache.kafka.common.serialization.StringSerializer.class);
        return new KafkaAuditEventSender(new KafkaTemplate<>(new DefaultKafkaProducerFactory<String, String>(props)), sendTimeoutMs + 5000);
    }

    @Bean
    AuditRelay auditRelay(JdbcTemplate jdbc, PlatformTransactionManager tm, AuditEventSender sender, MeterRegistry meters,
                          @Value("${audit.relay.topic:audit.events.ticketing.v1}") String topic,
                          @Value("${audit.relay.batch-size:100}") int batch,
                          @Value("${audit.relay.lease-seconds:60}") long leaseSeconds,
                          @Value("${audit.relay.backoff-base-seconds:1}") long baseSeconds,
                          @Value("${audit.relay.backoff-max-seconds:300}") long maxSeconds) {
        this.relay = new AuditRelay(jdbc, tm, sender, topic, batch, Duration.ofSeconds(leaseSeconds), Duration.ofSeconds(baseSeconds), Duration.ofSeconds(maxSeconds), meters);
        AuditRelayBacklogMetrics.register(jdbc, meters);
        return relay;
    }

    @Bean
    AuditRelayScheduler auditRelayScheduler(AuditRelay auditRelay) {
        return new AuditRelayScheduler(auditRelay, worker);
    }

    public static class AuditRelayScheduler {
        private final AuditRelay relay;
        private final String worker;

        AuditRelayScheduler(AuditRelay relay, String worker) {
            this.relay = relay;
            this.worker = worker;
        }

        @Scheduled(fixedDelayString = "${audit.relay.poll-delay-ms:1500}")
        public void poll() {
            relay.runOnce(worker);
        }
    }

    private static String host() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "ticketing";
        }
    }
}
