package com.ticketing.shared.storage;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.UUID;

/**
 * The same RustFS image the development stack pins (digest of 1.0.7), started through Testcontainers, with the same
 * least-privilege provisioning as scripts/object-storage: one application user restricted to the public-media bucket.
 * A second bucket exists only to prove that the application user cannot reach it.
 */
public final class RustFsTestSupport {

    public static final String IMAGE = "rustfs/rustfs@sha256:69bd3c4d8d79b74723bfd68c9fbd9085155d4d4b44a5a136d87502f3075cc68c";
    public static final String MEDIA_BUCKET = "ticketing-public-media";
    public static final String OTHER_BUCKET = "ticketing-private-documents";

    public final GenericContainer<?> container;
    public final String rootKey = "root" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    public final String rootSecret = UUID.randomUUID().toString().replace("-", "");
    public final String appKey = "app" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    public final String appSecret = UUID.randomUUID().toString().replace("-", "");

    public RustFsTestSupport() {
        container = new GenericContainer<>(DockerImageName.parse(IMAGE))
                .withExposedPorts(9000)
                .withEnv("RUSTFS_ACCESS_KEY", rootKey)
                .withEnv("RUSTFS_SECRET_KEY", rootSecret)
                .withEnv("RUSTFS_ADDRESS", ":9000")
                .withEnv("RUSTFS_CONSOLE_ENABLE", "false")
                .withEnv("RUSTFS_OBS_LOGGER_LEVEL", "error")
                .waitingFor(Wait.forHttp("/health").forPort(9000).withStartupTimeout(Duration.ofSeconds(90)))
                .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withMemory(512L * 1024 * 1024));
    }

    public RustFsTestSupport start() throws Exception {
        container.start();
        provision();
        return this;
    }

    public String endpoint() {
        return "http://" + container.getHost() + ":" + container.getMappedPort(9000);
    }

    private void provision() throws Exception {
        String policy = "{\\\"Version\\\":\\\"2012-10-17\\\",\\\"Statement\\\":["
                + "{\\\"Effect\\\":\\\"Allow\\\",\\\"Action\\\":[\\\"s3:ListBucket\\\",\\\"s3:GetBucketLocation\\\"],\\\"Resource\\\":[\\\"arn:aws:s3:::" + MEDIA_BUCKET + "\\\"]},"
                + "{\\\"Effect\\\":\\\"Allow\\\",\\\"Action\\\":[\\\"s3:GetObject\\\",\\\"s3:PutObject\\\",\\\"s3:DeleteObject\\\"],\\\"Resource\\\":[\\\"arn:aws:s3:::" + MEDIA_BUCKET + "/*\\\"]}]}";
        String script = String.join(" && ",
                "rc alias set local http://localhost:9000 \"$RUSTFS_ACCESS_KEY\" \"$RUSTFS_SECRET_KEY\"",
                "rc mb local/" + MEDIA_BUCKET,
                "rc mb local/" + OTHER_BUCKET,
                "echo \"" + policy + "\" > /tmp/policy.json",
                "rc admin policy create local/ ticketing-media-rw /tmp/policy.json",
                "rc admin user add local/ " + appKey + " " + appSecret,
                "rc admin policy attach local/ ticketing-media-rw --user " + appKey);
        var result = container.execInContainer("sh", "-c", script);
        if (result.getExitCode() != 0) {
            throw new IllegalStateException("RustFS provisioning failed: " + result.getStderr() + result.getStdout().replace(appSecret, "***"));
        }
    }

    public void stop() {
        container.stop();
    }
}
