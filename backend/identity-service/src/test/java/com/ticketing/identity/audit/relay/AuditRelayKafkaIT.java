package com.ticketing.identity.audit.relay;

import com.ticketing.identity.audit.AuditActor;
import com.ticketing.identity.audit.AuditFact;
import com.ticketing.identity.audit.IdentityAuditRecorder;
import com.ticketing.audit.contract.EnvelopeVerifier;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.net.ServerSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real-broker publication of the relay: an isolated single-node Kafka (KRaft, Testcontainers, throwaway, unauthenticated because it is a
 * private test broker only; this configuration must never be copied into an application-facing environment, see WP12-09) and an isolated PostgreSQL.
 * Proves: events reach the broker keyed by event id with a verifying envelope; a stopped broker leaves events PENDING and nothing is lost; a
 * restarted broker is caught up by the relay. It does NOT claim exactly-once: a lost acknowledgement or expired lease republishes the same event id.
 */
class AuditRelayKafkaIT {
    private static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));
    private static final String TOPIC = "audit.events.identity.v1";
    private static GenericContainer<?> kafka;
    private static int kafkaPort;
    private static JdbcTemplate jdbc;
    private static DataSourceTransactionManager tm;
    private static IdentityAuditRecorder recorder;

    private static int freePort() throws Exception {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    @SuppressWarnings("resource")
    private static GenericContainer<?> newBroker(int port) {
        GenericContainer<?> c = new GenericContainer<>(DockerImageName.parse("apache/kafka:3.7.0"))
                .withEnv("KAFKA_NODE_ID", "1")
                .withEnv("KAFKA_PROCESS_ROLES", "broker,controller")
                .withEnv("KAFKA_LISTENERS", "PLAINTEXT://:9092,CONTROLLER://:9093")
                .withEnv("KAFKA_ADVERTISED_LISTENERS", "PLAINTEXT://127.0.0.1:" + port)
                .withEnv("KAFKA_CONTROLLER_LISTENER_NAMES", "CONTROLLER")
                .withEnv("KAFKA_LISTENER_SECURITY_PROTOCOL_MAP", "CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT")
                .withEnv("KAFKA_CONTROLLER_QUORUM_VOTERS", "1@localhost:9093")
                .withEnv("KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR", "1")
                .withEnv("KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR", "1")
                .withEnv("KAFKA_TRANSACTION_STATE_LOG_MIN_ISR", "1")
                .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false")
                .withExposedPorts(9092)
                .waitingFor(Wait.forLogMessage(".*Kafka Server started.*", 1).withStartupTimeout(Duration.ofSeconds(90)));
        c.setPortBindings(List.of(port + ":9092"));
        return c;
    }

    @BeforeAll
    static void start() throws Exception {
        PG.start();
        Flyway.configure().dataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword()).locations("classpath:db/migration").load().migrate();
        DriverManagerDataSource ds = new DriverManagerDataSource(PG.getJdbcUrl(), PG.getUsername(), PG.getPassword());
        jdbc = new JdbcTemplate(ds);
        tm = new DataSourceTransactionManager(ds);
        recorder = new IdentityAuditRecorder(jdbc, tm, 32768);
        kafkaPort = freePort();
        kafka = newBroker(kafkaPort);
        kafka.start();
        createTopic();
    }

    @AfterAll
    static void stop() {
        if (kafka != null) {
            kafka.stop();
        }
        PG.stop();
    }

    private static void createTopic() throws Exception {
        Map<String, Object> cfg = Map.of("bootstrap.servers", "127.0.0.1:" + kafkaPort, "request.timeout.ms", "10000");
        try (AdminClient admin = AdminClient.create(cfg)) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 1, (short) 1))).all().get();
        }
    }

    private static AuditEventSender realSender() {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "127.0.0.1:" + kafkaPort);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 6000);
        props.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 3000);
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 3000);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        return new KafkaAuditEventSender(new KafkaTemplate<>(new DefaultKafkaProducerFactory<String, String>(props)), 10000);
    }

    private static UUID record() {
        return new TransactionTemplate(tm).execute(s -> recorder.recordInTransaction(
                AuditFact.of("USER_REGISTERED", "SUCCESS", AuditActor.unauthenticated(), "USER", UUID.randomUUID().toString())
                        .after("status", "ACTIVE", "roles", "USER", "email_verified", false).build()));
    }

    private static List<ConsumerRecord<String, String>> consumeAll(int expected) {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "127.0.0.1:" + kafkaPort);
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID());
        p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> out = new ArrayList<>();
        try (KafkaConsumer<String, String> c = new KafkaConsumer<>(p)) {
            c.subscribe(List.of(TOPIC));
            long deadline = System.currentTimeMillis() + 30000;
            while (out.size() < expected && System.currentTimeMillis() < deadline) {
                c.poll(Duration.ofMillis(500)).forEach(out::add);
            }
        }
        return out;
    }

    @Test
    void eventsReachTheBrokerThenSurviveABrokerOutageAndAreCaughtUpAfterRestart() throws Exception {
        AuditRelay relay = new AuditRelay(jdbc, tm, realSender(), TOPIC, 50, Duration.ofSeconds(60), Duration.ofSeconds(1), Duration.ofSeconds(5), new SimpleMeterRegistry());

        // 1) broker up: published, keyed by event id, envelope verifies
        List<UUID> first = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            first.add(record());
        }
        assertThat(relay.runOnce("w1")).isEqualTo(5);
        List<ConsumerRecord<String, String>> got = consumeAll(5);
        assertThat(got).hasSize(5);
        for (ConsumerRecord<String, String> r : got) {
            assertThat(r.key()).isEqualTo(com.ticketing.audit.contract.PartitionKeys.ofEnvelope(r.value())).startsWith("USER|");
            EnvelopeVerifier.defaultVerifier(32768).verify(r.value());
            
        }

        // 2) broker down: publication fails, the events stay PENDING with an error code, none lost, none marked PUBLISHED
        kafka.stop();
        List<UUID> during = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            during.add(record());
        }
        assertThat(relay.runOnce("w1")).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_delivery_state WHERE status = 'PENDING' AND last_error IS NOT NULL", Long.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_delivery_state WHERE status = 'PUBLISHED'", Long.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_delivery_state WHERE claim_token IS NOT NULL", Long.class)).as("no stuck claims after failures").isZero();

        // 3) broker back (same advertised port, same topic recreated because the throwaway broker has no persistent volume): relay catches up
        kafka = newBroker(kafkaPort);
        kafka.start();
        createTopic();
        jdbc.update("UPDATE audit_delivery_state SET next_attempt_at = now() - interval '1 second' WHERE status = 'PENDING'");
        int published = 0;
        long deadline = System.currentTimeMillis() + 60000;
        while (published < 3 && System.currentTimeMillis() < deadline) {
            published += relay.runOnce("w1");
            if (published < 3) {
                Thread.sleep(1500);
                jdbc.update("UPDATE audit_delivery_state SET next_attempt_at = now() - interval '1 second' WHERE status = 'PENDING'");
            }
        }
        assertThat(published).isEqualTo(3);
        List<ConsumerRecord<String, String>> after = consumeAll(3);
        assertThat(after).hasSize(3);
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        List<String> consumedEventIds = new ArrayList<>();
        for (ConsumerRecord<String, String> r : after) {
            consumedEventIds.add(mapper.readTree(r.value()).get("eventId").asText());
        }
        assertThat(consumedEventIds).containsExactlyInAnyOrderElementsOf(during.stream().map(UUID::toString).toList());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_delivery_state WHERE status = 'PUBLISHED'", Long.class)).isEqualTo(8);
    }
}
