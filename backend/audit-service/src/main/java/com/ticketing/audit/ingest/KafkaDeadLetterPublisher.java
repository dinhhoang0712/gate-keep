package com.ticketing.audit.ingest;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.StringSerializer;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Dead-letter producer: acks=all, idempotent, bounded wait. The original value is carried verbatim; origin and reason travel as headers. */
public class KafkaDeadLetterPublisher implements DeadLetterPublisher, AutoCloseable {
    private final KafkaProducer<String, String> producer;
    private final String topic;
    private final long timeoutMs;

    public KafkaDeadLetterPublisher(IngestionProperties p) {
        this.topic = p.getDltTopic();
        this.timeoutMs = p.getDltSendTimeout().toMillis();
        Map<String, Object> cfg = new java.util.HashMap<>(p.securityClientProperties());
        cfg.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, p.getBootstrapServers());
        cfg.put(ProducerConfig.ACKS_CONFIG, "all");
        cfg.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, "true");
        cfg.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, String.valueOf(timeoutMs));
        cfg.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, String.valueOf(timeoutMs + 5000));
        cfg.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, String.valueOf(timeoutMs));
        this.producer = new KafkaProducer<>(cfg, new StringSerializer(), new StringSerializer());
    }

    @Override
    public void publish(String sourceTopic, int partition, long offset, String key, String value, String kind, String reasonCode) throws Exception {
        // Keyed by origin coordinates so a retried publication of the same record lands on the same DLT partition.
        var record = new ProducerRecord<String, String>(topic, sourceTopic + "-" + partition + "-" + offset, value);
        record.headers().add(new RecordHeader("x-source-topic", sourceTopic.getBytes(StandardCharsets.UTF_8)));
        record.headers().add(new RecordHeader("x-source-partition", Integer.toString(partition).getBytes(StandardCharsets.UTF_8)));
        record.headers().add(new RecordHeader("x-source-offset", Long.toString(offset).getBytes(StandardCharsets.UTF_8)));
        record.headers().add(new RecordHeader("x-failure-kind", kind.getBytes(StandardCharsets.UTF_8)));
        record.headers().add(new RecordHeader("x-failure-reason", reasonCode.getBytes(StandardCharsets.UTF_8)));
        if (key != null) {
            record.headers().add(new RecordHeader("x-source-key", key.getBytes(StandardCharsets.UTF_8)));
        }
        producer.send(record).get(timeoutMs + 5000, TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        producer.close(java.time.Duration.ofSeconds(5));
    }
}
