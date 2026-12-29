package com.ticketing.support;

import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditActor;
import com.ticketing.shared.domain.AuditFact;
import com.ticketing.audit.contract.PayloadAllowlist;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * In-memory {@link AuditPort} for unit tests. Beyond collecting facts it enforces the sanitization contract on every fact it receives, so any
 * unit test that exercises an audited path also proves that the path emits only allowlisted keys, scalar values and no secret-looking key names
 * (the same checks the real recorder performs against the schema and the central allowlist plus the Ticketing delta).
 */
public class RecordingAuditPort implements AuditPort {
    private static final PayloadAllowlist ALLOWLIST = PayloadAllowlist.fromClasspath("/contract/payload-allowlist.json");
    private static final Pattern KEY = Pattern.compile("^[a-z][a-z0-9_]{0,63}$");
    private static final Pattern FORBIDDEN = Pattern.compile("password|passwd|token|secret|apikey|api_key|private|authorization|credential|qr|signature|cookie");

    public final List<AuditFact> facts = new ArrayList<>();
    public final List<UUID> ids = new ArrayList<>();
    private final Set<UUID> seen = new HashSet<>();
    public AuditActor actor = AuditActor.user(UUID.fromString("00000000-0000-0000-0000-0000000000a1"), List.of("ADMIN"), "TEST");
    public boolean durableOnly;

    @Override
    public AuditActor currentActor() {
        return actor;
    }

    @Override
    public UUID record(AuditFact fact) {
        UUID id = UUID.randomUUID();
        accept(id, fact);
        return id;
    }

    @Override
    public boolean recordOnce(UUID eventId, AuditFact fact) {
        if (!seen.add(eventId)) {
            return false;
        }
        accept(eventId, fact);
        return true;
    }

    @Override
    public UUID recordDurably(AuditFact fact) {
        return record(fact);
    }

    @Override
    public boolean recordOnceDurably(UUID eventId, AuditFact fact) {
        return recordOnce(eventId, fact);
    }

    public List<String> actions() {
        return facts.stream().map(AuditFact::action).toList();
    }

    public AuditFact only(String action) {
        List<AuditFact> m = facts.stream().filter(f -> f.action().equals(action)).toList();
        if (m.size() != 1) {
            throw new AssertionError("expected exactly one " + action + " but recorded " + actions());
        }
        return m.get(0);
    }

    private void accept(UUID id, AuditFact fact) {
        check(fact, "before", fact.before());
        check(fact, "after", fact.after());
        check(fact, "metadata", fact.metadata());
        if (!ALLOWLIST.knowsAction(fact.action())) {
            throw new AssertionError("action not in the allowlist: " + fact.action());
        }
        facts.add(fact);
        ids.add(id);
    }

    private static void check(AuditFact fact, String section, Map<String, Object> payload) {
        if (payload == null) {
            return;
        }
        for (var e : payload.entrySet()) {
            String key = e.getKey();
            if (!KEY.matcher(key).matches() || FORBIDDEN.matcher(key).find()) {
                throw new AssertionError(fact.action() + "." + section + " has a forbidden key name: " + key);
            }
            if (!ALLOWLIST.keys(fact.action(), section).contains(key)) {
                throw new AssertionError(fact.action() + "." + section + " key is not allowlisted: " + key);
            }
            Object v = e.getValue();
            if (!(v == null || v instanceof String || v instanceof Integer || v instanceof Long || v instanceof Boolean)) {
                throw new AssertionError(fact.action() + "." + section + "." + key + " is not a scalar: " + v.getClass());
            }
            if (v instanceof String s && s.length() > 512) {
                throw new AssertionError(fact.action() + "." + section + "." + key + " exceeds 512 characters");
            }
        }
    }
}
