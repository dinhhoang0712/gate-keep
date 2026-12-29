package com.ticketing.audit.ingest;

/** The record could not be processed now but may succeed later (database or DLT unavailable): never acknowledged, partition paused and retried. */
public final class TransientIngestionException extends RuntimeException {
    public TransientIngestionException(String reason, Throwable cause) {
        super(reason, cause);
    }
}
