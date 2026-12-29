package com.ticketing.audit.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

/**
 * Kafka partition key of an audit event (BATCH-12 decision): {@code resourceType|encode(resourceId)}, or the event id when the event has no usable
 * resource id. Events about the same resource therefore share a partition and keep the order in which the BROKER received them for that key. This
 * is NOT a global order and NOT the order in which the business transactions committed: the relay is at-least-once, claims run concurrently and
 * retries can reorder publication. Consumers must never infer business commit order from partition order; idempotency is by event id.
 * <p>
 * Encoding is RFC 3986 percent-encoding of the UTF-8 bytes (unreserved characters {@code A-Z a-z 0-9 - . _ ~} stay), so the {@code |} separator and
 * any control or non-ASCII character can never make two different (type, id) pairs collide. A UUID is unaffected. The encoded id is limited to
 * {@value #MAX_ENCODED_ID} characters; longer ids fall back to the event id.
 */
public final class PartitionKeys {
    public static final int MAX_ENCODED_ID = 128;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PartitionKeys() {
    }

    public static String of(String resourceType, String resourceId, String eventId) {
        if (resourceType == null || resourceType.isBlank() || !resourceType.matches("[A-Z][A-Z0-9_]{0,63}") || resourceId == null || resourceId.isBlank()) {
            return eventId;
        }
        String encoded = encode(resourceId);
        return encoded.length() > MAX_ENCODED_ID ? eventId : resourceType + "|" + encoded;
    }

    /** Derives the key from a published envelope (JSON text). */
    public static String ofEnvelope(String envelopeJson) {
        try {
            JsonNode root = MAPPER.readTree(envelopeJson);
            JsonNode id = root.path("resource").path("id");
            return of(root.path("resource").path("type").asText(null), id.isTextual() ? id.asText() : null, root.path("eventId").asText());
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("Not an audit envelope", e);
        }
    }

    static String encode(String value) {
        StringBuilder out = new StringBuilder();
        for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.' || c == '_' || c == '~') {
                out.append((char) c);
            } else {
                out.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16))).append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
            }
        }
        return out.toString();
    }
}
