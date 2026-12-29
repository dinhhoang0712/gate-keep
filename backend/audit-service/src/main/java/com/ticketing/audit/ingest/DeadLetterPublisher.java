package com.ticketing.audit.ingest;

/** Publishes a quarantined record to the dead-letter topic. Throws when the broker did not durably accept it (the caller then retries). */
public interface DeadLetterPublisher {
    void publish(String sourceTopic, int partition, long offset, String key, String value, String kind, String reasonCode) throws Exception;
}
