package com.ticketing.audit.contract;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

/**
 * Canonical serialization v1.1 (doc 06): members sorted by UTF-16 code-unit order, no insignificant whitespace, RFC 8785 string
 * escaping, integers only, UTF-8 output. Fingerprint = SHA-256 of the canonical envelope without the fingerprint member.
 */
public final class CanonicalJson {
    private CanonicalJson() {
    }

    @SuppressWarnings("unchecked")
    public static String canonicalize(Object v) {
        if (v == JsonNull.INSTANCE) {
            return "null";
        }
        if (v instanceof Boolean b) {
            return b ? "true" : "false";
        }
        if (v instanceof Long l) {
            return Long.toString(l);
        }
        if (v instanceof String s) {
            return quote(s);
        }
        if (v instanceof List<?> list) {
            StringJoiner j = new StringJoiner(",", "[", "]");
            for (Object x : list) {
                j.add(canonicalize(x));
            }
            return j.toString();
        }
        if (v instanceof Map<?, ?> m) {
            List<String> keys = new ArrayList<>(((Map<String, Object>) m).keySet());
            Collections.sort(keys); // String.compareTo is UTF-16 code-unit order, as RFC 8785 requires
            StringJoiner j = new StringJoiner(",", "{", "}");
            for (String k : keys) {
                j.add(quote(k) + ":" + canonicalize(m.get(k)));
            }
            return j.toString();
        }
        throw new ContractException("UNSUPPORTED_VALUE");
    }

    static String quote(String s) {
        StringBuilder o = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"' -> o.append("\\\"");
                case '\\' -> o.append("\\\\");
                case '\b' -> o.append("\\b");
                case '\t' -> o.append("\\t");
                case '\n' -> o.append("\\n");
                case '\f' -> o.append("\\f");
                case '\r' -> o.append("\\r");
                default -> {
                    if (ch < 0x20) {
                        o.append(String.format("\\u%04x", (int) ch));
                    } else {
                        o.append(ch);
                    }
                }
            }
        }
        return o.append('"').toString();
    }

    public static String sha256Hex(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
