package com.ticketing.audit.contract;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Validator for exactly the draft-07 keywords used by audit-event-schema.json (type, enum, const, pattern, maxLength, minimum,
 * maximum, maxItems, maxProperties, required, properties, additionalProperties, propertyNames, items, allOf, if/then, not,
 * format=uuid). It works on the strict parser's object model, so floats cannot even reach it. An unknown keyword fails closed
 * (the schema is not silently under-enforced). Errors carry JSON-pointer-like paths and rule names, never input values.
 */
public final class JsonSchemaSubset {
    private static final List<String> ANNOTATIONS = List.of("$schema", "$id", "title", "description", "format");
    private static final List<String> KNOWN = List.of("type", "enum", "const", "pattern", "maxLength", "minimum", "maximum", "maxItems",
            "maxProperties", "required", "properties", "additionalProperties", "propertyNames", "items", "allOf", "if", "then", "not");
    private static final Pattern UUID = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private final JsonNode root;

    public JsonSchemaSubset(JsonNode root) {
        this.root = root;
        assertKnownKeywords(root);
    }

    public List<String> validate(Object value) {
        List<String> errors = new ArrayList<>();
        check(root, value, "", errors);
        return errors;
    }

    private void assertKnownKeywords(JsonNode schema) {
        if (!schema.isObject()) {
            return;
        }
        Iterator<Map.Entry<String, JsonNode>> it = schema.fields();
        while (it.hasNext()) {
            var e = it.next();
            String k = e.getKey();
            if (!KNOWN.contains(k) && !ANNOTATIONS.contains(k)) {
                throw new IllegalStateException("Unsupported schema keyword: " + k);
            }
            JsonNode v = e.getValue();
            switch (k) {
                case "properties" -> v.fields().forEachRemaining(p -> assertKnownKeywords(p.getValue()));
                case "allOf" -> v.forEach(this::assertKnownKeywords);
                case "additionalProperties", "propertyNames", "items", "if", "then", "not" -> assertKnownKeywords(v);
                default -> {
                }
            }
        }
    }

    private boolean matches(JsonNode schema, Object value) {
        List<String> tmp = new ArrayList<>();
        check(schema, value, "", tmp);
        return tmp.isEmpty();
    }

    @SuppressWarnings("unchecked")
    private void check(JsonNode s, Object v, String path, List<String> err) {
        if (s.has("type") && !typeOk(s.get("type"), v)) {
            err.add(path + ":type");
            return;
        }
        if (s.has("enum")) {
            boolean found = false;
            for (JsonNode n : s.get("enum")) {
                found |= equalsJson(n, v);
            }
            if (!found) {
                err.add(path + ":enum");
            }
        }
        if (s.has("const") && !equalsJson(s.get("const"), v)) {
            err.add(path + ":const");
        }
        if (v instanceof String str) {
            if (s.has("pattern") && !Pattern.compile(s.get("pattern").asText()).matcher(str).find()) {
                err.add(path + ":pattern");
            }
            if (s.has("maxLength") && str.codePointCount(0, str.length()) > s.get("maxLength").asInt()) {
                err.add(path + ":maxLength");
            }
            if ("uuid".equals(s.path("format").asText()) && !UUID.matcher(str).matches()) {
                err.add(path + ":format");
            }
        }
        if (v instanceof Long l) {
            if (s.has("minimum") && l < s.get("minimum").asLong()) {
                err.add(path + ":minimum");
            }
            if (s.has("maximum") && l > s.get("maximum").asLong()) {
                err.add(path + ":maximum");
            }
        }
        if (v instanceof List<?> list) {
            if (s.has("maxItems") && list.size() > s.get("maxItems").asInt()) {
                err.add(path + ":maxItems");
            }
            if (s.has("items")) {
                for (int i = 0; i < list.size(); i++) {
                    check(s.get("items"), list.get(i), path + "/" + i, err);
                }
            }
        }
        if (v instanceof Map<?, ?> raw) {
            Map<String, Object> m = (Map<String, Object>) raw;
            if (s.has("maxProperties") && m.size() > s.get("maxProperties").asInt()) {
                err.add(path + ":maxProperties");
            }
            if (s.has("required")) {
                for (JsonNode r : s.get("required")) {
                    if (!m.containsKey(r.asText())) {
                        err.add(path + "/" + r.asText() + ":required");
                    }
                }
            }
            JsonNode props = s.get("properties");
            for (Map.Entry<String, Object> e : m.entrySet()) {
                String child = path + "/" + e.getKey();
                if (s.has("propertyNames") && !matches(s.get("propertyNames"), e.getKey())) {
                    err.add(child + ":propertyNames");
                }
                if (props != null && props.has(e.getKey())) {
                    check(props.get(e.getKey()), e.getValue(), child, err);
                } else if (s.has("additionalProperties")) {
                    JsonNode ap = s.get("additionalProperties");
                    if (ap.isBoolean()) {
                        if (!ap.asBoolean()) {
                            err.add(child + ":additionalProperties");
                        }
                    } else {
                        check(ap, e.getValue(), child, err);
                    }
                }
            }
        }
        if (s.has("allOf")) {
            for (JsonNode sub : s.get("allOf")) {
                check(sub, v, path, err);
            }
        }
        if (s.has("if") && matches(s.get("if"), v) && s.has("then")) {
            check(s.get("then"), v, path, err);
        }
        if (s.has("not") && matches(s.get("not"), v)) {
            err.add(path + ":not");
        }
    }

    private static boolean typeOk(JsonNode t, Object v) {
        if (t.isArray()) {
            for (JsonNode n : t) {
                if (typeOk(n, v)) {
                    return true;
                }
            }
            return false;
        }
        return switch (t.asText()) {
            case "string" -> v instanceof String;
            case "integer" -> v instanceof Long;
            case "boolean" -> v instanceof Boolean;
            case "object" -> v instanceof Map;
            case "array" -> v instanceof List;
            case "null" -> v == JsonNull.INSTANCE;
            default -> throw new IllegalStateException("Unsupported schema type: " + t.asText());
        };
    }

    private static boolean equalsJson(JsonNode n, Object v) {
        if (n.isNull()) {
            return v == JsonNull.INSTANCE;
        }
        if (n.isTextual()) {
            return v instanceof String s && s.equals(n.asText());
        }
        if (n.isBoolean()) {
            return v instanceof Boolean b && b == n.asBoolean();
        }
        if (n.isIntegralNumber()) {
            return v instanceof Long l && l == n.asLong();
        }
        return false;
    }
}
