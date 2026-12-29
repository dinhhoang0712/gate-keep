package com.ticketing.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

class CurrentAuthorityClientBoundedFailureTest {

    private static final String SERVICE_SECRET = "test-only-current-authority-secret-value";
    private static final String VALID_RESPONSE =
            "{\"status\":\"ACTIVE\",\"roles\":[\"USER\"],\"emailVerified\":true}";

    private HttpServer server;
    private ExecutorService serverExecutor;
    private ExecutorService requestExecutor;
    private AtomicInteger requestCount;
    private volatile int responseStatus;
    private volatile String responseBody;
    private volatile CountDownLatch requestEntered;
    private volatile CountDownLatch responseReleased;

    @BeforeEach
    void startAuthorityServer() throws IOException {
        requestCount = new AtomicInteger();
        responseStatus = 200;
        responseBody = VALID_RESPONSE;
        requestEntered = new CountDownLatch(1);
        responseReleased = new CountDownLatch(0);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverExecutor = Executors.newCachedThreadPool();
        requestExecutor = Executors.newSingleThreadExecutor();
        server.setExecutor(serverExecutor);
        server.createContext("/internal/v1/authority/check", exchange -> {
            requestCount.incrementAndGet();
            requestEntered.countDown();
            try {
                if (!responseReleased.await(2, TimeUnit.SECONDS)) {
                    send(exchange, 504, "");
                    return;
                }
                send(exchange, responseStatus, responseBody);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                send(exchange, 500, "");
            }
        });
        server.start();
    }

    @AfterEach
    void stopAuthorityServer() {
        if (responseReleased != null) {
            responseReleased.countDown();
        }
        if (server != null) {
            server.stop(0);
        }
        if (requestExecutor != null) {
            requestExecutor.shutdownNow();
        }
        if (serverExecutor != null) {
            serverExecutor.shutdownNow();
        }
    }

    @Test
    void rejectsRequestsAboveTheBoundAndReleasesThePermitAfterSuccess() throws Exception {
        responseReleased = new CountDownLatch(1);
        CurrentAuthorityClient client = client(1, 1_000);
        Future<CurrentAuthority> firstRequest = requestExecutor.submit(() -> client.resolve(jwt()));

        assertThat(requestEntered.await(1, TimeUnit.SECONDS)).isTrue();
        assertUnavailable(() -> client.resolve(jwt()));
        responseReleased.countDown();

        assertThat(firstRequest.get(2, TimeUnit.SECONDS))
                .isEqualTo(new CurrentAuthority("ACTIVE", java.util.List.of("USER"), true));
        assertThat(client.resolve(jwt()))
                .isEqualTo(new CurrentAuthority("ACTIVE", java.util.List.of("USER"), true));
        assertThat(requestCount).hasValue(2);
    }

    @Test
    void releasesThePermitAfterServerErrorAndResponseTimeout() throws Exception {
        CurrentAuthorityClient client = client(1, 100);
        responseStatus = 500;
        assertUnavailable(() -> client.resolve(jwt()));

        responseStatus = 200;
        assertThat(client.resolve(jwt()).status()).isEqualTo("ACTIVE");

        requestEntered = new CountDownLatch(1);
        responseReleased = new CountDownLatch(1);
        Future<Void> timedRequest = requestExecutor.submit(() -> {
            assertUnavailable(() -> client.resolve(jwt()));
            return null;
        });
        assertThat(requestEntered.await(1, TimeUnit.SECONDS)).isTrue();
        timedRequest.get(1, TimeUnit.SECONDS);

        responseReleased.countDown();
        assertThat(client.resolve(jwt()).status()).isEqualTo("ACTIVE");
        assertThat(requestCount).hasValue(4);
    }

    private CurrentAuthorityClient client(int maxConcurrentRequests, int readTimeoutMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(500);
        requestFactory.setReadTimeout(readTimeoutMs);
        RestClient restClient = RestClient.builder()
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                .requestFactory(requestFactory)
                .build();
        return new CurrentAuthorityClient(restClient, SERVICE_SECRET, maxConcurrentRequests);
    }

    private static void assertUnavailable(Runnable request) {
        assertThatThrownBy(request::run)
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode().value())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value());
    }

    private static Jwt jwt() {
        Instant now = Instant.now();
        return Jwt.withTokenValue("synthetic.jwt")
                .header("alg", "RS256")
                .subject("buyer@example.test")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .build();
    }

    private static void send(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (status == 200) {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
        }
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
