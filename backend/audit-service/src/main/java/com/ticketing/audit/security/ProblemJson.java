package com.ticketing.audit.security;

import org.springframework.http.HttpStatus;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * problem+json body shared by the security filters and the query error handler. It lives in {@code security} so that package never depends on
 * {@code query} (BATCH-12B: the former query &lt;-&gt; security cycle). Request values are never echoed.
 */
public final class ProblemJson {
    private ProblemJson() {
    }

    public static Map<String, Object> problem(HttpStatus status, String code) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "about:blank");
        m.put("title", status.getReasonPhrase());
        m.put("status", status.value());
        m.put("code", code);
        return m;
    }
}
