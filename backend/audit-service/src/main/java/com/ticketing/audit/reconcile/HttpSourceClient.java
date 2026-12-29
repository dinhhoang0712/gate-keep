package com.ticketing.audit.reconcile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@link SourceClient} over the source service's internal HTTP endpoints, authenticated with the dedicated credential header. */
public class HttpSourceClient implements SourceClient {
    static final String HEADER = "X-Audit-Reconciliation-Credential";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String baseUrl;
    private final String credential;
    private final HttpClient http;
    private final java.time.Duration requestTimeout;

    public HttpSourceClient(String baseUrl, String credential, java.time.Duration connectTimeout, java.time.Duration requestTimeout) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.credential = credential;
        this.requestTimeout = requestTimeout;
        this.http = HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public Page manifest(String afterEventId, int limit) throws SourceUnavailableException {
        String url = baseUrl + "/internal/audit-source/manifest?limit=" + limit
                + (afterEventId == null ? "" : "&afterEventId=" + URLEncoder.encode(afterEventId, StandardCharsets.UTF_8));
        HttpResponse<String> r = send(url);
        if (r.statusCode() != 200) {
            throw new SourceUnavailableException(statusReason(r.statusCode()), null);
        }
        try {
            JsonNode root = JSON.readTree(r.body());
            List<Entry> out = new ArrayList<>();
            String previous = afterEventId;
            for (JsonNode n : root.path("events")) {
                String id = UUID.fromString(n.path("eventId").asText()).toString();
                String fp = n.path("fingerprint").asText();
                if (!fp.matches("[0-9a-f]{64}") || (previous != null && id.compareTo(previous) <= 0)) {
                    throw new SourceUnavailableException("MANIFEST_MALFORMED", null); // unordered/invalid pages are never trusted
                }
                previous = id;
                out.add(new Entry(id, fp, n.path("deliveryStatus").isNull() ? null : n.path("deliveryStatus").asText(),
                        n.path("publishedAt").isNull() || n.path("publishedAt").isMissingNode() ? null : Instant.parse(n.path("publishedAt").asText()),
                        Instant.parse(n.path("createdAt").asText())));
            }
            JsonNode next = root.path("nextAfterEventId");
            String nextId = next.isNull() || next.isMissingNode() ? null : UUID.fromString(next.asText()).toString();
            if (nextId != null && (out.isEmpty() || !nextId.equals(out.get(out.size() - 1).eventId()))) {
                throw new SourceUnavailableException("MANIFEST_MALFORMED", null);
            }
            return new Page(out, nextId);
        } catch (SourceUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new SourceUnavailableException("MANIFEST_MALFORMED", e);
        }
    }

    @Override
    public Optional<String> envelope(String eventId) throws SourceUnavailableException {
        HttpResponse<String> r = send(baseUrl + "/internal/audit-source/events/" + URLEncoder.encode(eventId, StandardCharsets.UTF_8));
        if (r.statusCode() == 404) {
            return Optional.empty();
        }
        if (r.statusCode() != 200) {
            throw new SourceUnavailableException(statusReason(r.statusCode()), null);
        }
        return Optional.of(r.body());
    }

    private HttpResponse<String> send(String url) throws SourceUnavailableException {
        try {
            return http.send(HttpRequest.newBuilder(URI.create(url)).timeout(requestTimeout).header(HEADER, credential == null ? "" : credential)
                    .header("Accept", "application/json").GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new SourceUnavailableException("SOURCE_UNREACHABLE", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SourceUnavailableException("INTERRUPTED", e);
        }
    }

    private static String statusReason(int status) {
        return status == 401 || status == 403 ? "SOURCE_CREDENTIAL_REJECTED" : "SOURCE_HTTP_" + status;
    }
}
