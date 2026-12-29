package com.ticketing.audit.ingest;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRebalanceListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.WakeupException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Consumer loop for the source topics. Offsets are committed only after {@link IngestionProcessor#process} returned (stored, duplicate or
 * quarantined with its dead-letter publication). When a record fails transiently, that partition alone is paused with an exponential backoff
 * and re-read from the failed record; other partitions keep flowing. A crash or restart resumes from the last committed offset and the
 * idempotent insert absorbs the redelivery (at-least-once, not exactly-once).
 */
public class IngestionConsumer implements Runnable, AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(IngestionConsumer.class);

    private final IngestionProperties props;
    private final IngestionProcessor processor;
    private final KafkaConsumer<String, String> consumer;
    private final Map<TopicPartition, Long> resumeAtMillis = new HashMap<>();
    private final Map<TopicPartition, Integer> failures = new HashMap<>();
    /** Offsets of durably handled records not yet committed; kept across loop iterations so a failed commit is retried, never forgotten. */
    private final Map<TopicPartition, OffsetAndMetadata> pending = new HashMap<>();
    private volatile boolean running = true;
    private volatile Thread thread;

    private final java.util.concurrent.atomic.AtomicLong lag = new java.util.concurrent.atomic.AtomicLong(-1);
    private final java.util.concurrent.atomic.AtomicLong lastPollMillis = new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());
    private long nextLagSample;

    public IngestionConsumer(IngestionProperties props, IngestionProcessor processor) {
        this(props, processor, null);
    }

    public IngestionConsumer(IngestionProperties props, IngestionProcessor processor, io.micrometer.core.instrument.MeterRegistry meters) {
        this.props = props;
        this.processor = processor;
        if (meters != null) {
            // -1 = not sampled yet / unknown (never reported as zero lag)
            meters.gauge("audit_ingest_consumer_lag_records", lag);
            meters.gauge("audit_ingest_consumer_seconds_since_poll", lastPollMillis, v -> (System.currentTimeMillis() - v.get()) / 1000.0);
        }
        Properties c = new Properties();
        c.putAll(props.securityClientProperties());
        c.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, props.getBootstrapServers());
        c.put(ConsumerConfig.GROUP_ID_CONFIG, props.getGroupId());
        c.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false");
        c.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        c.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, String.valueOf(props.getMaxPollRecords()));
        c.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        c.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        this.consumer = new KafkaConsumer<>(c);
    }

    public void start() {
        thread = new Thread(this, "audit-ingest");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void run() {
        consumer.subscribe(List.copyOf(props.getTopics().keySet()), new ConsumerRebalanceListener() {
            @Override
            public void onPartitionsRevoked(Collection<TopicPartition> partitions) {
                partitions.forEach(p -> {
                    resumeAtMillis.remove(p);
                    failures.remove(p);
                    pending.remove(p); // no longer ours; the new owner resumes from the last committed offset
                });
            }

            @Override
            public void onPartitionsAssigned(Collection<TopicPartition> partitions) {
            }
        });
        try {
            while (running) {
                resumeDue();
                ConsumerRecords<String, String> batch = consumer.poll(props.getPollTimeout());
                lastPollMillis.set(System.currentTimeMillis());
                sampleLag();
                Map<TopicPartition, OffsetAndMetadata> commit = pending;
                for (TopicPartition tp : batch.partitions()) {
                    for (ConsumerRecord<String, String> r : batch.records(tp)) {
                        try {
                            processor.process(r.topic(), r.partition(), r.offset(), r.key(), r.value());
                            commit.put(tp, new OffsetAndMetadata(r.offset() + 1));
                            failures.remove(tp);
                        } catch (TransientIngestionException e) {
                            hold(tp, r.offset(), e);
                            break; // later records of this partition are re-read after the pause; order within the partition is kept
                        } catch (RuntimeException e) {
                            hold(tp, r.offset(), new TransientIngestionException("UNEXPECTED", e)); // never ack an unclassified failure
                            break;
                        }
                    }
                }
                if (!commit.isEmpty()) {
                    try {
                        consumer.commitSync(commit);
                        commit.clear();
                    } catch (RuntimeException e) {
                        // The consumer position is already ahead, so keep the offsets and retry on the next iteration (a rebalance may also
                        // simply redeliver the records, which the idempotent insert absorbs).
                        log.warn("Offset commit failed ({}); will retry", e.getClass().getSimpleName());
                    }
                }
            }
        } catch (WakeupException ignored) {
            // shutdown
        } finally {
            consumer.close(Duration.ofSeconds(5));
        }
    }

    /** Lag = end offset - consumer position over the assigned partitions, sampled on the consumer thread (KafkaConsumer is not thread-safe). */
    private void sampleLag() {
        long now = System.currentTimeMillis();
        if (now < nextLagSample) {
            return;
        }
        nextLagSample = now + props.getLagSampleInterval().toMillis();
        try {
            var assigned = consumer.assignment();
            if (assigned.isEmpty()) {
                lag.set(0);
                return;
            }
            Map<TopicPartition, Long> ends = consumer.endOffsets(assigned, Duration.ofSeconds(5));
            long total = 0;
            for (TopicPartition tp : assigned) {
                total += Math.max(0, ends.getOrDefault(tp, 0L) - consumer.position(tp));
            }
            lag.set(total);
        } catch (RuntimeException e) {
            lag.set(-1); // unknown, e.g. the broker is unreachable or refused the request: alert on -1 too
        }
    }

    private void hold(TopicPartition tp, long offset, TransientIngestionException e) {
        int n = failures.merge(tp, 1, Integer::sum);
        long backoff = Math.min(props.getMaxBackoff().toMillis(), props.getInitialBackoff().toMillis() << Math.min(n - 1, 20));
        consumer.seek(tp, offset);
        consumer.pause(List.of(tp));
        resumeAtMillis.put(tp, System.currentTimeMillis() + backoff);
        log.warn("Holding {} at offset {} for {} ms (attempt {}): {}", tp, offset, backoff, n, e.getMessage());
    }

    private void resumeDue() {
        long now = System.currentTimeMillis();
        var due = resumeAtMillis.entrySet().stream().filter(en -> en.getValue() <= now).map(Map.Entry::getKey).toList();
        if (!due.isEmpty()) {
            consumer.resume(due);
            due.forEach(resumeAtMillis::remove);
        }
    }

    @Override
    public void close() {
        running = false;
        consumer.wakeup();
        Thread t = thread;
        if (t != null) {
            try {
                t.join(10000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
