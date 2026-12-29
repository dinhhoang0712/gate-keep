package com.ticketing.audit.reconcile;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The production HTTP client against a local stub: credential header, 404 vs failure, malformed/unordered pages, timeouts. */
class HttpSourceClientTest {
    static final String A = "00000000-0000-0000-0000-000000000001";
    static final String B = "00000000-0000-0000-0000-000000000002";
    static final String FP = "a".repeat(64);
    HttpServer server;
    final AtomicReference<String> seenCredential = new AtomicReference<>();

    private HttpSourceClient start(int status, String body, long delayMs) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            seenCredential.set(ex.getRequestHeaders().getFirst("X-Audit-Reconciliation-Credential"));
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
            }
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, b.length == 0 ? -1 : b.length);
            if (b.length > 0) {
                ex.getResponseBody().write(b);
            }
            ex.close();
        });
        server.start();
        return new HttpSourceClient("http://127.0.0.1:" + server.getAddress().getPort(), "c".repeat(40), Duration.ofSeconds(1), Duration.ofMillis(500));
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static String page(String... ids) {
        StringBuilder sb = new StringBuilder("{\"events\":[");
        for (int i = 0; i < ids.length; i++) {
            sb.append(i > 0 ? "," : "").append("{\"eventId\":\"").append(ids[i]).append("\",\"fingerprint\":\"").append(FP)
                    .append("\",\"deliveryStatus\":\"PUBLISHED\",\"publishedAt\":\"2030-01-01T00:00:00Z\",\"createdAt\":\"2030-01-01T00:00:00Z\"}");
        }
        return sb.append("],\"nextAfterEventId\":").append(ids.length > 0 ? "\"" + ids[ids.length - 1] + "\"" : "null").append("}").toString();
    }

    @Test
    void sendsTheCredentialAndParsesAnOrderedPage() throws Exception {
        var c = start(200, page(A, B), 0);
        var p = c.manifest(null, 10);
        assertThat(p.events()).extracting(SourceClient.Entry::eventId).containsExactly(A, B);
        assertThat(p.nextAfterEventId()).isEqualTo(B);
        assertThat(seenCredential.get()).isEqualTo("c".repeat(40));
    }

    @Test
    void aRejectedCredentialAndServerErrorsAreSourceUnavailableNeverAnEmptyPage() throws Exception {
        for (int status : new int[] {401, 403, 500, 503}) {
            var c = start(status, "", 0);
            assertThatThrownBy(() -> c.manifest(null, 10)).isInstanceOfSatisfying(SourceUnavailableException.class,
                    e -> assertThat(e.reason()).isEqualTo(status == 401 || status == 403 ? "SOURCE_CREDENTIAL_REJECTED" : "SOURCE_HTTP_" + status));
            stop();
        }
    }

    @Test
    void unorderedMalformedOrTruncatedPagesAreNeverTrusted() throws Exception {
        for (String body : new String[] {page(B, A), "{\"events\":[", "not json", page(A).replace(FP, "xyz")}) {
            var c = start(200, body, 0);
            assertThatThrownBy(() -> c.manifest(null, 10)).isInstanceOfSatisfying(SourceUnavailableException.class, e -> assertThat(e.reason()).isEqualTo("MANIFEST_MALFORMED"));
            stop();
        }
    }

    @Test
    void notFoundIsAnAnswerButEveryOtherFailureIsNot() throws Exception {
        var notFound = start(404, "", 0);
        assertThat(notFound.envelope(A)).isEmpty();
        stop();
        var found = start(200, "{\"eventId\":\"" + A + "\"}", 0);
        assertThat(found.envelope(A)).contains("{\"eventId\":\"" + A + "\"}");
        stop();
        var broken = start(500, "", 0);
        assertThatThrownBy(() -> broken.envelope(A)).isInstanceOf(SourceUnavailableException.class);
    }

    @Test
    void aSlowOrDeadSourceTimesOutAsUnavailable() throws Exception {
        var slow = start(200, page(A), 3000);
        assertThatThrownBy(() -> slow.manifest(null, 10)).isInstanceOfSatisfying(SourceUnavailableException.class, e -> assertThat(e.reason()).isEqualTo("SOURCE_UNREACHABLE"));
        stop();
        var dead = new HttpSourceClient("http://127.0.0.1:1", "c".repeat(40), Duration.ofMillis(300), Duration.ofMillis(300));
        assertThatThrownBy(() -> dead.envelope(A)).isInstanceOf(SourceUnavailableException.class);
    }
}
