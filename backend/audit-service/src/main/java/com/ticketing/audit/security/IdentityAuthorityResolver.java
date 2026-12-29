package com.ticketing.audit.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;

/** Calls Identity's private {@code POST /internal/v1/authority/check}: bounded concurrency, hard timeouts, no caching, fail closed. */
public class IdentityAuthorityResolver implements AuthorityResolver {
    private static final String HEADER = "X-Ticketing-Service-Credential"; // the header name Identity defines for its private authority endpoint
    private static final List<String> KNOWN_ROLES = List.of("USER", "ADMIN", "ORGANIZER");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient http;
    private final String url;
    private final String credential;
    private final Duration readTimeout;
    private final Semaphore permits;

    public IdentityAuthorityResolver(AuditSecurityProperties p) {
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(p.getConnectTimeoutMs())).followRedirects(HttpClient.Redirect.NEVER).build();
        String base = p.getAuthorityBaseUrl();
        this.url = (base.endsWith("/") ? base.substring(0, base.length() - 1) : base) + "/internal/v1/authority/check";
        this.credential = p.getAuthoritySharedSecret();
        this.readTimeout = Duration.ofMillis(p.getReadTimeoutMs());
        this.permits = new Semaphore(p.getMaxConcurrentChecks(), true);
    }

    @Override
    public CurrentAuthority resolve(String bearerToken) {
        if (credential == null || credential.length() < 32 || !permits.tryAcquire()) {
            throw new Unavailable(null);
        }
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(readTimeout)
                    .header("Authorization", "Bearer " + bearerToken).header(HEADER, credential)
                    .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() == 401 || r.statusCode() == 403) {
                throw new Denied();
            }
            if (r.statusCode() != 200) {
                throw new Unavailable(null);
            }
            JsonNode n = JSON.readTree(r.body());
            List<String> roles = new ArrayList<>();
            for (JsonNode role : n.path("roles")) {
                if (!KNOWN_ROLES.contains(role.asText())) {
                    throw new Unavailable(null);
                }
                roles.add(role.asText());
            }
            String status = n.path("status").asText(null);
            if (status == null || roles.isEmpty()) {
                throw new Unavailable(null);
            }
            UUID id = null;
            try {
                id = n.hasNonNull("userId") ? UUID.fromString(n.get("userId").asText()) : null;
            } catch (IllegalArgumentException malformed) {
                id = null; // never guess an id
            }
            return new CurrentAuthority(status, roles, n.path("emailVerified").asBoolean(false), id);
        } catch (IOException e) {
            throw new Unavailable(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable(e);
        } finally {
            permits.release();
        }
    }
}
