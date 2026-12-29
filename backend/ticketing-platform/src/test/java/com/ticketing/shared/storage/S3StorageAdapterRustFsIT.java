package com.ticketing.shared.storage;

import com.ticketing.shared.storage.s3.S3StorageAdapter;
import com.ticketing.shared.storage.s3.S3StorageConfig;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real S3 API compatibility gate: AWS SDK v2 (SigV4, path-style) against the pinned RustFS image. No mocks. */
class S3StorageAdapterRustFsIT {

    static RustFsTestSupport rustfs;
    static S3StorageAdapter adapter;
    static S3Client sdk;

    static StorageProperties props(String endpoint, String key, String secret) {
        var p = new StorageProperties();
        p.setEndpoint(endpoint);
        p.setAccessKey(key);
        p.setSecretKey(secret);
        p.setConnectTimeoutMs(500);
        p.setReadTimeoutMs(3000);
        return p;
    }

    @BeforeAll
    static void start() throws Exception {
        rustfs = new RustFsTestSupport().start();
        var cfg = new S3StorageConfig();
        sdk = invokeClient(cfg, props(rustfs.endpoint(), rustfs.appKey, rustfs.appSecret));
        adapter = new S3StorageAdapter(sdk);
    }

    static S3Client invokeClient(S3StorageConfig cfg, StorageProperties p) throws Exception {
        var m = S3StorageConfig.class.getDeclaredMethod("s3Client", StorageProperties.class);
        m.setAccessible(true);
        return (S3Client) m.invoke(cfg, p);
    }

    @AfterAll
    static void stop() {
        if (sdk != null) sdk.close();
        if (rustfs != null) rustfs.stop();
    }

    static String sha(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    static String key() {
        return "events/" + UUID.randomUUID() + "/banner.jpg";
    }

    @Test
    void roundTripPreservesBytesContentTypeAndLength() throws Exception {
        byte[] data = new byte[200_000];
        new java.util.Random(7).nextBytes(data);
        String k = key();
        adapter.put(RustFsTestSupport.MEDIA_BUCKET, k, data, "image/jpeg", sha(data));
        var head = adapter.head(RustFsTestSupport.MEDIA_BUCKET, k).orElseThrow();
        assertThat(head.contentLength()).isEqualTo(data.length);
        assertThat(head.contentType()).isEqualTo("image/jpeg");
        var got = adapter.get(RustFsTestSupport.MEDIA_BUCKET, k);
        assertThat(got.contentType()).isEqualTo("image/jpeg");
        assertThat(sha(got.content())).isEqualTo(sha(data));
    }

    @Test
    void repeatedPutOfTheSameKeyIsIdempotent() throws Exception {
        byte[] data = "same-bytes".getBytes(StandardCharsets.UTF_8);
        String k = key();
        adapter.put(RustFsTestSupport.MEDIA_BUCKET, k, data, "image/png", sha(data));
        adapter.put(RustFsTestSupport.MEDIA_BUCKET, k, data, "image/png", sha(data));
        assertThat(adapter.get(RustFsTestSupport.MEDIA_BUCKET, k).content()).isEqualTo(data);
        var listed = sdk.listObjectsV2(ListObjectsV2Request.builder().bucket(RustFsTestSupport.MEDIA_BUCKET).prefix(k).build());
        assertThat(listed.contents()).hasSize(1);
    }

    @Test
    void aWrongSha256IsRejectedAndNothingIsStored() throws Exception {
        byte[] data = "payload".getBytes(StandardCharsets.UTF_8);
        String k = key();
        String wrong = sha("other".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> adapter.put(RustFsTestSupport.MEDIA_BUCKET, k, data, "image/png", wrong))
                .isInstanceOf(ObjectStorageException.class);
        assertThat(adapter.head(RustFsTestSupport.MEDIA_BUCKET, k)).isEmpty();
    }

    @Test
    void missingObjectIsReportedAndDeleteIsIdempotent() {
        String k = key();
        assertThat(adapter.head(RustFsTestSupport.MEDIA_BUCKET, k)).isEmpty();
        assertThatThrownBy(() -> adapter.get(RustFsTestSupport.MEDIA_BUCKET, k)).isInstanceOf(ObjectNotFoundException.class);
        adapter.delete(RustFsTestSupport.MEDIA_BUCKET, k); // no error
    }

    @Test
    void deleteRemovesTheObject() throws Exception {
        byte[] data = "to-delete".getBytes(StandardCharsets.UTF_8);
        String k = key();
        adapter.put(RustFsTestSupport.MEDIA_BUCKET, k, data, "image/png", sha(data));
        adapter.delete(RustFsTestSupport.MEDIA_BUCKET, k);
        assertThat(adapter.head(RustFsTestSupport.MEDIA_BUCKET, k)).isEmpty();
    }

    @Test
    void applicationCredentialsCannotTouchAnotherBucketOrAdministerStorage() throws Exception {
        byte[] data = "secret-doc".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> adapter.put(RustFsTestSupport.OTHER_BUCKET, key(), data, "application/pdf", sha(data)))
                .isInstanceOf(ObjectStorageException.class).hasMessageContaining("403");
        assertThatThrownBy(() -> adapter.get(RustFsTestSupport.OTHER_BUCKET, key())).isInstanceOf(ObjectStorageException.class)
                .isNotInstanceOf(ObjectNotFoundException.class);
        assertThatThrownBy(() -> sdk.createBucket(CreateBucketRequest.builder().bucket("rogue-bucket").build()))
                .hasMessageContaining("403");
        assertThatThrownBy(() -> sdk.listObjectsV2(ListObjectsV2Request.builder().bucket(RustFsTestSupport.OTHER_BUCKET).build()))
                .hasMessageContaining("403");
    }

    @Test
    void privateBucketsRejectAnonymousAndBadlySignedRequests() throws Exception {
        byte[] data = "visible-only-with-credentials".getBytes(StandardCharsets.UTF_8);
        String k = key();
        adapter.put(RustFsTestSupport.MEDIA_BUCKET, k, data, "image/png", sha(data));
        var http = HttpClient.newHttpClient();
        var anonymous = http.send(HttpRequest.newBuilder(URI.create(rustfs.endpoint() + "/" + RustFsTestSupport.MEDIA_BUCKET + "/" + k)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(anonymous.statusCode()).isEqualTo(403);
        // Valid access key, wrong secret: SigV4 verification must fail.
        var wrong = invokeClient(new S3StorageConfig(), props(rustfs.endpoint(), rustfs.appKey, "definitely-not-the-secret-value"));
        try (wrong) {
            assertThatThrownBy(() -> new S3StorageAdapter(wrong).get(RustFsTestSupport.MEDIA_BUCKET, k)).isInstanceOf(ObjectStorageException.class);
        }
    }

    @Test
    void unsafeKeysAreRefusedBeforeAnyNetworkCall() {
        for (String bad : new String[]{"../etc/passwd", "events/../x", "/absolute", "events//double", "name with space.png", "dir/", "", "a\\b"}) {
            assertThatThrownBy(() -> adapter.head(RustFsTestSupport.MEDIA_BUCKET, bad)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void unreachableStorageIsReportedAsUnavailable() throws Exception {
        var dead = invokeClient(new S3StorageConfig(), props("http://127.0.0.1:1", "k", "s"));
        try (dead) {
            var a = new S3StorageAdapter(dead);
            assertThatThrownBy(() -> a.get(RustFsTestSupport.MEDIA_BUCKET, key())).isInstanceOf(ObjectStorageUnavailableException.class);
            assertThatThrownBy(() -> a.put(RustFsTestSupport.MEDIA_BUCKET, key(), new byte[]{1}, "image/png", sha(new byte[]{1})))
                    .isInstanceOf(ObjectStorageUnavailableException.class);
        }
    }

    /** Docker re-publishes the host port on restart and Testcontainers caches the old one, so ask Docker directly. */
    static String freshEndpoint(RustFsTestSupport own) {
        var ports = own.container.getDockerClient().inspectContainerCmd(own.container.getContainerId()).exec().getNetworkSettings().getPorts().getBindings();
        var binding = ports.entrySet().stream().filter(e -> e.getKey().getPort() == 9000).findFirst().orElseThrow().getValue();
        return "http://127.0.0.1:" + binding[0].getHostPortSpec();
    }

    @Test
    void objectsSurviveAServerRestart() throws Exception {
        // Dedicated container: Docker Desktop re-publishes the host port on restart, so it must not be shared with the other tests.
        var own = new RustFsTestSupport().start();
        try {
            byte[] data = "survives-restart".getBytes(StandardCharsets.UTF_8);
            String k = key();
            try (var before = invokeClient(new S3StorageConfig(), props(own.endpoint(), own.appKey, own.appSecret))) {
                new S3StorageAdapter(before).put(RustFsTestSupport.MEDIA_BUCKET, k, data, "image/png", sha(data));
            }
            own.container.getDockerClient().restartContainerCmd(own.container.getContainerId()).exec();
            long deadline = System.currentTimeMillis() + 90_000;
            while (true) {
                try (var after = invokeClient(new S3StorageConfig(), props(freshEndpoint(own), own.appKey, own.appSecret))) {
                    var got = new S3StorageAdapter(after).get(RustFsTestSupport.MEDIA_BUCKET, k);
                    assertThat(got.content()).isEqualTo(data);
                    assertThat(got.contentType()).isEqualTo("image/png");
                    break;
                } catch (ObjectStorageUnavailableException stillStarting) {
                    if (System.currentTimeMillis() > deadline) throw stillStarting;
                    Thread.sleep(1000);
                }
            }
        } finally {
            own.stop();
        }
    }
}
