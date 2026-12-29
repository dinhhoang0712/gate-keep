package com.ticketing.audit.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Per-action allowlist of the keys that may appear in before/after/metadata (doc 06 Sanitization, defence in depth on the consumer
 * side). Fail-closed: an action without an entry is rejected, so a source integration work package must add its actions here
 * together with their sanitization tests. The key-name secret screen of the schema (propertyNames "not") applies on top.
 */
public final class PayloadAllowlist {
    private final Map<String, Map<String, Set<String>>> byAction;

    private PayloadAllowlist(Map<String, Map<String, Set<String>>> byAction) {
        this.byAction = byAction;
    }

    public static PayloadAllowlist fromClasspath(String resource) {
        try (InputStream in = PayloadAllowlist.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing classpath resource " + resource);
            }
            return fromJson(new ObjectMapper().readTree(in));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read allowlist " + resource, e);
        }
    }

    public static PayloadAllowlist fromJson(JsonNode root) {
        Map<String, Map<String, Set<String>>> m = new HashMap<>();
        Iterator<Map.Entry<String, JsonNode>> actions = root.get("actions").fields();
        while (actions.hasNext()) {
            var a = actions.next();
            Map<String, Set<String>> sections = new HashMap<>();
            for (String section : new String[] {"before", "after", "metadata"}) {
                Set<String> keys = new HashSet<>();
                a.getValue().path(section).forEach(k -> keys.add(k.asText()));
                sections.put(section, keys);
            }
            m.put(a.getKey(), sections);
        }
        return new PayloadAllowlist(m);
    }

    /**
     * Union of this (central, authoritative) allowlist and a source-owned DELTA proposal. The delta exists only until the coordinating
     * session merges the proposed keys into the central allowlist; keys the central file already holds make the delta a no-op, and a delta
     * can never remove or narrow a central key. The delta file lives next to the source and is reported as a shared-contract change.
     */
    public PayloadAllowlist withDelta(PayloadAllowlist delta) {
        Map<String, Map<String, Set<String>>> merged = new HashMap<>();
        byAction.forEach((action, sections) -> {
            Map<String, Set<String>> copy = new HashMap<>();
            sections.forEach((section, keys) -> copy.put(section, new HashSet<>(keys)));
            merged.put(action, copy);
        });
        delta.byAction.forEach((action, sections) -> {
            Map<String, Set<String>> target = merged.computeIfAbsent(action, a -> new HashMap<>());
            sections.forEach((section, keys) -> target.computeIfAbsent(section, x -> new HashSet<>()).addAll(keys));
        });
        return new PayloadAllowlist(merged);
    }

    /** Keys the delta would ADD to the central allowlist, as {@code ACTION.section -> keys}; empty once the central file has adopted it. */
    public Map<String, Set<String>> keysMissingFrom(PayloadAllowlist central) {
        Map<String, Set<String>> missing = new java.util.TreeMap<>();
        byAction.forEach((action, sections) -> sections.forEach((section, keys) -> {
            Set<String> have = central.byAction.getOrDefault(action, Map.of()).getOrDefault(section, Set.of());
            Set<String> gap = new java.util.TreeSet<>(keys);
            gap.removeAll(have);
            if (!gap.isEmpty()) {
                missing.put(action + "." + section, gap);
            }
        }));
        return missing;
    }

    public Set<String> actions() {
        return java.util.Collections.unmodifiableSet(byAction.keySet());
    }

    public Set<String> keys(String action, String section) {
        return java.util.Collections.unmodifiableSet(byAction.getOrDefault(action, Map.of()).getOrDefault(section, Set.of()));
    }

    public boolean knowsAction(String action) {
        return byAction.containsKey(action);
    }

    /** @return null when every key is allowed, otherwise a rejection code (never containing the offending value). */
    @SuppressWarnings("unchecked")
    public String violation(String action, Map<String, Object> envelope) {
        Map<String, Set<String>> allowed = byAction.get(action);
        if (allowed == null) {
            return "ACTION_NOT_ALLOWLISTED";
        }
        for (String section : new String[] {"before", "after", "metadata"}) {
            Object value = envelope.get(section);
            if (value instanceof Map<?, ?> map) {
                for (String key : ((Map<String, Object>) map).keySet()) {
                    if (!allowed.get(section).contains(key)) {
                        return "PAYLOAD_KEY_NOT_ALLOWLISTED";
                    }
                }
            }
        }
        return null;
    }
}
