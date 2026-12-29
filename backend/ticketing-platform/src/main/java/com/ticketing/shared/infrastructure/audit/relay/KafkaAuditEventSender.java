package com.ticketing.shared.infrastructure.audit.relay;

import org.springframework.kafka.core.KafkaTemplate;

import java.util.concurrent.TimeUnit;

/** Broker-acknowledged publication (acks=all, idempotent producer, bounded wait). Acknowledgement means broker receipt only, not central storage. */
public class KafkaAuditEventSender implements AuditEventSender {
    private final KafkaTemplate<String, String> template;
    private final long timeoutMillis;

    public KafkaAuditEventSender(KafkaTemplate<String, String> template, long timeoutMillis) {
        this.template = template;
        this.timeoutMillis = timeoutMillis;
    }

    @Override
    public void send(String topic, String key, String value) throws Exception {
        template.send(topic, key, value).get(timeoutMillis, TimeUnit.MILLISECONDS);
    }
}
