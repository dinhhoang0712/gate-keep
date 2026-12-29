package com.ticketing.audit.ingest;

import com.ticketing.audit.persistence.AuditEventRepository;
import com.ticketing.audit.persistence.AuditPostgresSupportAccess;
import com.ticketing.audit.persistence.IngestionFailureRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.net.ServerSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WP12-06 on a real broker (throwaway single-node KRaft Testcontainers broker, unauthenticated, private to this test - never copy this
 * configuration into an application-facing environment) and an isolated PostgreSQL. Proves ingestion, duplicate publication, quarantine to
 * a real DLT topic, central-database outage with partition pause and recovery, DLT outage recovery, consumer crash/restart without loss, and
 * a broker outage. Delivery is at-least-once; nothing here claims exactly-once.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class IngestionKafkaIT {
    static final String ID_TOPIC = "audit.events.identity.v1";
    static final String TK_TOPIC = "audit.events.ticketing.v1";
    static final String DLT = "audit.events.dlt.v1";
    static int port;
    static GenericContainer<?> kafka;
    static final AtomicLong seq = new AtomicLong(5000);

    static int freePort() {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("resource")
    static GenericContainer<?> newBroker(int p) {
        GenericContainer<?> c = new GenericContainer<>(DockerImageName.parse("apache/kafka:3.7.0"))
                .withEnv("KAFKA_NODE_ID", "1").withEnv("KAFKA_PROCESS_ROLES", "broker,controller")
                .withEnv("KAFKA_LISTENERS", "PLAINTEXT://:9092,CONTROLLER://:9093")
                .withEnv("KAFKA_ADVERTISED_LISTENERS", "PLAINTEXT://127.0.0.1:" + p)
                .withEnv("KAFKA_CONTROLLER_LISTENER_NAMES", "CONTROLLER")
                .withEnv("KAFKA_LISTENER_SECURITY_PROTOCOL_MAP", "CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT")
                .withEnv("KAFKA_CONTROLLER_QUORUM_VOTERS", "1@localhost:9093")
                .withEnv("KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR", "1")
                .withEnv("KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR", "1")
                .withEnv("KAFKA_TRANSACTION_STATE_LOG_MIN_ISR", "1")
                .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false")
                .withExposedPorts(9092)
                .waitingFor(Wait.forLogMessage(".*Kafka Server started.*", 1).withStartupTimeout(Duration.ofSeconds(90)));
        c.setPortBindings(List.of(p + ":9092"));
        return c;
    }

    static void createTopics() throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of("bootstrap.servers", "127.0.0.1:" + port, "request.timeout.ms", "10000"))) {
            admin.createTopics(List.of(new NewTopic(ID_TOPIC, 2, (short) 1), new NewTopic(TK_TOPIC, 2, (short) 1), new NewTopic(DLT, 1, (short) 1))).all().get();
        }
    }

    @BeforeAll
    static void startBroker() throws Exception {
        port = freePort();
        kafka = newBroker(port);
        kafka.start();
        createTopics();
    }

    @AfterAll
    static void stopBroker() {
        if (kafka != null) {
            kafka.stop();
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        AuditPostgresSupportAccess.register(r);
    }

    @Autowired AuditEventRepository events;
    @Autowired IngestionFailureRepository failures;
    @Autowired JdbcTemplate jdbc;

    private final List<AutoCloseable> toClose = new ArrayList<>();
    private final AtomicBoolean dltDown = new AtomicBoolean();
    private final AtomicBoolean crashAfterDlt = new AtomicBoolean();

    /** Simulates the process dying right after the dead-letter publication succeeded and before the offset was acknowledged. */
    static final class SimulatedCrash extends Error {
        SimulatedCrash() {
            super("simulated crash after DLT publication");
        }
    }

    @AfterEach
    void closeAll() throws Exception {
        for (AutoCloseable c : toClose) {
            c.close();
        }
        toClose.clear();
    }

    private IngestionProperties props(String group) {
        IngestionProperties p = new IngestionProperties();
        p.setBootstrapServers("127.0.0.1:" + port);
        p.setGroupId(group);
        p.setInitialBackoff(Duration.ofMillis(300));
        p.setMaxBackoff(Duration.ofSeconds(2));
        p.setDltSendTimeout(Duration.ofSeconds(5));
        return p;
    }

    private IngestionConsumer startConsumer(String group) {
        IngestionProperties p = props(group);
        KafkaDeadLetterPublisher real = new KafkaDeadLetterPublisher(p);
        toClose.add(real);
        DeadLetterPublisher toggled = (t, pa, o, k, v, kind, reason) -> {
            if (dltDown.get()) {
                throw new java.io.IOException("dlt outage (injected)");
            }
            real.publish(t, pa, o, k, v, kind, reason);
            if (crashAfterDlt.compareAndSet(true, false)) {
                throw new SimulatedCrash();
            }
        };
        IngestionConsumer c = new IngestionConsumer(p, new IngestionProcessor(events, failures, toggled, p, new SimpleMeterRegistry()));
        c.start();
        toClose.add(c);
        return c;
    }

    private static KafkaProducer<String, String> producer() {
        return new KafkaProducer<>(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "127.0.0.1:" + port, ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, "true", ProducerConfig.MAX_BLOCK_MS_CONFIG, "5000"), new StringSerializer(), new StringSerializer());
    }

    private static void send(String topic, String key, String value) throws Exception {
        try (KafkaProducer<String, String> p = producer()) {
            p.send(new ProducerRecord<>(topic, key, value)).get();
        }
    }

    private static String keyOf(String json) {
        return com.ticketing.audit.contract.PartitionKeys.ofEnvelope(json);
    }

    private long stored(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id = ?", Long.class, id);
    }

    private static void await(String what, BooleanSupplier cond) throws Exception {
        long end = System.currentTimeMillis() + 45000;
        while (System.currentTimeMillis() < end) {
            if (cond.getAsBoolean()) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("timed out waiting for: " + what);
    }

    private long committed(String group, String topic) {
        try (AdminClient admin = AdminClient.create(Map.of("bootstrap.servers", "127.0.0.1:" + port))) {
            long sum = 0;
            for (var o : admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata().get().entrySet()) {
                if (o.getKey().topic().equals(topic) && o.getValue() != null) {
                    sum += o.getValue().offset();
                }
            }
            return sum;
        } catch (Exception e) {
            return -1;
        }
    }

    private long endSum(String topic) {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "127.0.0.1:" + port);
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (KafkaConsumer<String, String> c = new KafkaConsumer<>(p)) {
            var tps = c.partitionsFor(topic).stream().map(i -> new org.apache.kafka.common.TopicPartition(topic, i.partition())).toList();
            return c.endOffsets(tps).values().stream().mapToLong(Long::longValue).sum();
        }
    }

    private List<ConsumerRecord<String, String>> readDlt(int expected) {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "127.0.0.1:" + port);
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "dlt-reader-" + UUID.randomUUID());
        p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> out = new ArrayList<>();
        try (KafkaConsumer<String, String> c = new KafkaConsumer<>(p)) {
            c.subscribe(List.of(DLT));
            long end = System.currentTimeMillis() + 30000;
            while (out.size() < expected && System.currentTimeMillis() < end) {
                c.poll(Duration.ofMillis(500)).forEach(out::add);
            }
        }
        return out;
    }

    @Test
    void bothSourceTopicsAreIngestedAndADuplicatePublicationAddsNothing() throws Exception {
        startConsumer("g-basic");
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        String ja = IngestFixtures.role(a, seq.incrementAndGet());
        String jb = IngestFixtures.device(b, seq.incrementAndGet());
        send(ID_TOPIC, keyOf(ja), ja);
        send(TK_TOPIC, keyOf(jb), jb);
        send(ID_TOPIC, keyOf(ja), ja); // duplicate publication (at-least-once relay)
        await("both stored", () -> stored(a) == 1 && stored(b) == 1);
        await("offsets committed past the duplicate", () -> {
            // a new group reads the topic from the beginning (other tests share it): fully caught up means committed == end offsets
            return committed("g-basic", ID_TOPIC) == endSum(ID_TOPIC) && committed("g-basic", TK_TOPIC) == endSum(TK_TOPIC);
        });
        assertThat(stored(a)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id = ?", Long.class, a)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT kafka_topic FROM audit_events WHERE event_id = ?", String.class, b)).isEqualTo(TK_TOPIC);
    }

    @Test
    void fingerprintConflictAndWrongSourceAreQuarantinedToTheRealDltAndDoNotBlockLaterEventsOnTheSamePartition() throws Exception {
        startConsumer("g-quarantine");
        UUID id = UUID.randomUUID();
        long s = seq.incrementAndGet();
        String first = IngestFixtures.role(id, s);
        String conflict = IngestFixtures.build("role-changed.json", id, s, m -> m.put("correlationId", "different"));
        UUID after = UUID.randomUUID();
        String later = IngestFixtures.role(after, seq.incrementAndGet());
        String wrongSource = IngestFixtures.device(UUID.randomUUID(), seq.incrementAndGet()); // ticketing envelope on the identity topic
        String sameKey = "USER|shared-partition-key";
        send(ID_TOPIC, sameKey, first);
        send(ID_TOPIC, sameKey, conflict);
        send(ID_TOPIC, sameKey, wrongSource);
        send(ID_TOPIC, sameKey, later);
        await("later event stored behind two quarantined records", () -> stored(after) == 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_ingestion_failures WHERE kind IN ('INTEGRITY_CONFLICT','SOURCE_MISMATCH')", Long.class)).isGreaterThanOrEqualTo(2);
        var dlt = readDlt(2);
        assertThat(dlt).hasSizeGreaterThanOrEqualTo(2);
        assertThat(dlt.stream().map(r -> new String(r.headers().lastHeader("x-failure-kind").value())).toList()).contains("INTEGRITY_CONFLICT", "SOURCE_MISMATCH");
    }

    @Test
    void centralDatabaseOutagePausesThePartitionAndEverythingIsIngestedAfterRecoveryWithNoLoss() throws Exception {
        startConsumer("g-dbout");
        UUID warm = UUID.randomUUID();
        String jw = IngestFixtures.role(warm, seq.incrementAndGet());
        send(ID_TOPIC, "k-warm", jw);
        await("warm-up stored", () -> stored(warm) == 1);
        try (var c = com.ticketing.audit.persistence.AuditPostgresSupportAccess.as("audit_migrator", com.ticketing.audit.persistence.AuditPostgresSupportAccess.migratorPassword());
             var st = c.createStatement()) {
            st.execute("ALTER TABLE audit_events RENAME TO audit_events_offline"); // central store unavailable for the runtime role
            List<UUID> ids = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                UUID id = UUID.randomUUID();
                ids.add(id);
                send(ID_TOPIC, "k-out", IngestFixtures.role(id, seq.incrementAndGet()));
            }
            Thread.sleep(3000);
            st.execute("ALTER TABLE audit_events_offline RENAME TO audit_events");
            await("all records ingested after recovery", () -> ids.stream().allMatch(i -> stored(i) == 1));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id = ?", Long.class, warm)).isEqualTo(1);
    }

    @Test
    void deadLetterOutageHoldsOnlyTheQuarantinedPartitionAndRecoversWhenTheTopicAcceptsAgain() throws Exception {
        startConsumer("g-dltout");
        dltDown.set(true);
        UUID bad = UUID.randomUUID();
        String badJson = IngestFixtures.build("role-changed.json", bad, seq.incrementAndGet(), m -> m.put("action", "NOT_A_CATALOG_ACTION"));
        send(ID_TOPIC, "k-dlt", badJson);
        await("failure is durable even though the DLT is down", () -> jdbc.queryForObject("SELECT count(*) FROM audit_ingestion_failures WHERE event_id = ?", Long.class, bad) >= 1);
        // another partition key / source keeps flowing while the DLT is down
        UUID ok = UUID.randomUUID();
        send(TK_TOPIC, "k-other", IngestFixtures.device(ok, seq.incrementAndGet()));
        await("unaffected topic ingested during DLT outage", () -> stored(ok) == 1);
        long before = committed("g-dltout", ID_TOPIC);
        dltDown.set(false);
        await("quarantined record acknowledged after the DLT recovered", () -> committed("g-dltout", ID_TOPIC) > before);
        assertThat(readDlt(1)).isNotEmpty();
    }

    @Test
    void consumerCrashAndRestartResumesWithoutLossAndRedeliveryIsAbsorbed() throws Exception {
        IngestionConsumer c1 = startConsumer("g-crash");
        UUID one = UUID.randomUUID();
        send(ID_TOPIC, "k-crash", IngestFixtures.role(one, seq.incrementAndGet()));
        await("first stored", () -> stored(one) == 1);
        c1.close(); // consumer stopped (crash/restart)
        UUID two = UUID.randomUUID();
        String j2 = IngestFixtures.role(two, seq.incrementAndGet());
        send(ID_TOPIC, "k-crash", j2);
        send(ID_TOPIC, "k-crash", j2); // relay redelivery while the consumer was down
        startConsumer("g-crash");
        await("second stored after restart", () -> stored(two) == 1);
        assertThat(stored(two)).isEqualTo(1);
        assertThat(stored(one)).isEqualTo(1);
    }

    @Test
    void brokerOutageThenRestartResumesIngestion() throws Exception {
        startConsumer("g-broker");
        UUID before = UUID.randomUUID();
        send(ID_TOPIC, "k-b", IngestFixtures.role(before, seq.incrementAndGet()));
        await("stored before outage", () -> stored(before) == 1);
        kafka.stop();
        Thread.sleep(3000);
        kafka = newBroker(port);
        kafka.start();
        createTopics();
        UUID after = UUID.randomUUID();
        send(ID_TOPIC, "k-b", IngestFixtures.role(after, seq.incrementAndGet()));
        await("stored after broker restart", () -> stored(after) == 1);
    }

    @Test
    void crashAfterDltPublicationBeforeAckRedeliversQuarantinesAgainAndNeverLosesOrSkipsTheRecord() throws Exception {
        crashAfterDlt.set(true);
        IngestionConsumer first = startConsumer("g-dltcrash");
        UUID bad = UUID.randomUUID();
        String badJson = IngestFixtures.build("role-changed.json", bad, seq.incrementAndGet(), m -> m.put("action", "NOT_A_CATALOG_ACTION"));
        UUID later = UUID.randomUUID();
        send(ID_TOPIC, "k-crash2", badJson);
        send(ID_TOPIC, "k-crash2", IngestFixtures.role(later, seq.incrementAndGet()));
        await("the crash happened after the DLT publication", () -> !crashAfterDlt.get());
        Thread.sleep(1500);
        assertThat(stored(later)).as("the record behind the poison one was not processed by the crashed consumer").isZero();
        first.close();
        startConsumer("g-dltcrash"); // restart: resumes from the last committed offset, i.e. redelivers the poison record
        await("redelivered, quarantined again, then the later record ingested", () -> stored(later) == 1);
        assertThat(jdbc.queryForObject("SELECT occurrences FROM audit_ingestion_failures WHERE event_id = ?", Integer.class, bad)).isEqualTo(2);
        var dlt = readDltFor(bad.toString(), 2);
        assertThat(dlt).as("at-least-once DLT: the same origin is published twice, never zero times").hasSize(2);
    }

    private List<ConsumerRecord<String, String>> readDltFor(String eventId, int expected) {
        var all = readDlt(1000);
        return all.stream().filter(r -> r.value() != null && r.value().contains(eventId)).toList();
    }
}
