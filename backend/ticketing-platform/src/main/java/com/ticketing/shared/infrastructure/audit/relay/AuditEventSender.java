package com.ticketing.shared.infrastructure.audit.relay;

/** Publication seam of the relay: returns only when the broker acknowledged the record, throws otherwise. Never called inside a database transaction. */
public interface AuditEventSender {
    void send(String topic, String key, String value) throws Exception;
}
