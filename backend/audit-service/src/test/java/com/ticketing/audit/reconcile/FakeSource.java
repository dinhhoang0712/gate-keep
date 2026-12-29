package com.ticketing.audit.reconcile;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

/** In-memory source ledger with the same manifest semantics as the real endpoint (keyset on event id, bounded pages), plus fault injection. */
public final class FakeSource implements SourceClient {
    public record Row(String envelope, String fingerprint, String status, Instant publishedAt) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    public final TreeMap<String, Row> rows = new TreeMap<>();
    final AtomicInteger manifestCalls = new AtomicInteger();
    volatile Runnable afterPage = () -> { };
    volatile int failOnManifestCall = -1;
    public volatile boolean failEnvelope;
    volatile boolean credentialRejected;

    public void put(String eventId, String envelope, String status, Instant publishedAt) throws Exception {
        rows.put(eventId.toLowerCase(), new Row(envelope, JSON.readTree(envelope).path("fingerprint").asText(), status, publishedAt));
    }

    @Override
    public synchronized Page manifest(String after, int limit) throws SourceUnavailableException {
        int call = manifestCalls.incrementAndGet();
        if (credentialRejected) {
            throw new SourceUnavailableException("SOURCE_CREDENTIAL_REJECTED", null);
        }
        if (failOnManifestCall == call) {
            throw new SourceUnavailableException("SOURCE_UNREACHABLE", null);
        }
        var tail = after == null ? rows : rows.tailMap(after, false);
        List<Entry> out = new ArrayList<>();
        String next = null;
        for (var e : tail.entrySet()) {
            if (out.size() == limit) {
                next = out.get(out.size() - 1).eventId();
                break;
            }
            out.add(new Entry(e.getKey(), e.getValue().fingerprint(), e.getValue().status(), e.getValue().publishedAt(), Instant.now()));
        }
        Page p = new Page(out, next);
        afterPage.run();
        return p;
    }

    @Override
    public synchronized Optional<String> envelope(String eventId) throws SourceUnavailableException {
        if (failEnvelope) {
            throw new SourceUnavailableException("SOURCE_UNREACHABLE", null);
        }
        return Optional.ofNullable(rows.get(eventId.toLowerCase())).map(Row::envelope);
    }
}
