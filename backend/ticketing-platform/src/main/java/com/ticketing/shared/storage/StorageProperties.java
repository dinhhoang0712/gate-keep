package com.ticketing.shared.storage;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Validated storage configuration ({@code ticketing.storage.*}). There is deliberately no fallback to PostgreSQL: if the
 * credentials are missing the application refuses to start, and if the provider fails an upload fails.
 */
@Validated
@ConfigurationProperties(prefix = "ticketing.storage")
public class StorageProperties {

    /** Only S3-compatible providers are supported (RustFS in development). */
    @Pattern(regexp = "s3", message = "ticketing.storage.provider must be 's3'")
    private String provider = "s3";
    @NotBlank
    @Pattern(regexp = "https?://[^\\s]+", message = "ticketing.storage.endpoint must be an http(s) URL")
    private String endpoint = "http://localhost:9000";
    @NotBlank
    private String region = "us-east-1";
    @NotBlank(message = "ticketing.storage.access-key must be set (OBJECT_STORAGE_APP_ACCESS_KEY)")
    private String accessKey;
    @NotBlank(message = "ticketing.storage.secret-key must be set (OBJECT_STORAGE_APP_SECRET_KEY)")
    private String secretKey;
    private boolean pathStyle = true;
    @Min(100) @Max(60_000)
    private int connectTimeoutMs = 2_000;
    @Min(100) @Max(120_000)
    private int readTimeoutMs = 10_000;
    @Valid @NotNull
    private Buckets buckets = new Buckets();
    @Valid @NotNull
    private Image image = new Image();
    @Valid @NotNull
    private Cleanup cleanup = new Cleanup();

    public static class Buckets {
        @NotBlank @Pattern(regexp = "[a-z0-9][a-z0-9.-]{2,62}")
        private String publicMedia = "ticketing-public-media";
        public String getPublicMedia() { return publicMedia; }
        public void setPublicMedia(String v) { this.publicMedia = v; }
    }

    public static class Image {
        @Min(1024) @Max(20 * 1024 * 1024)
        private long maxBytes = 5L * 1024 * 1024;
        @Min(1) @Max(100_000_000)
        private long maxPixels = 20_000_000L;
        @Min(100) @Max(8000)
        private int bannerWidth = 1600;
        @Min(100) @Max(8000)
        private int bannerHeight = 900;
        @Min(50) @Max(2000)
        private int thumbnailWidth = 480;
        @Min(50) @Max(2000)
        private int thumbnailHeight = 270;
        @Min(50) @Max(100)
        private int jpegQualityPercent = 85;
        public long getMaxBytes() { return maxBytes; }
        public void setMaxBytes(long v) { this.maxBytes = v; }
        public long getMaxPixels() { return maxPixels; }
        public void setMaxPixels(long v) { this.maxPixels = v; }
        public int getBannerWidth() { return bannerWidth; }
        public void setBannerWidth(int v) { this.bannerWidth = v; }
        public int getBannerHeight() { return bannerHeight; }
        public void setBannerHeight(int v) { this.bannerHeight = v; }
        public int getThumbnailWidth() { return thumbnailWidth; }
        public void setThumbnailWidth(int v) { this.thumbnailWidth = v; }
        public int getThumbnailHeight() { return thumbnailHeight; }
        public void setThumbnailHeight(int v) { this.thumbnailHeight = v; }
        public int getJpegQualityPercent() { return jpegQualityPercent; }
        public void setJpegQualityPercent(int v) { this.jpegQualityPercent = v; }
    }

    public static class Cleanup {
        private boolean enabled = true;
        @Min(1)
        private int abandonedAfterMinutes = 60;
        @Min(1) @Max(500)
        private int batchLimit = 50;
        @Min(1000)
        private long intervalMs = 600_000;
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean v) { this.enabled = v; }
        public int getAbandonedAfterMinutes() { return abandonedAfterMinutes; }
        public void setAbandonedAfterMinutes(int v) { this.abandonedAfterMinutes = v; }
        public int getBatchLimit() { return batchLimit; }
        public void setBatchLimit(int v) { this.batchLimit = v; }
        public long getIntervalMs() { return intervalMs; }
        public void setIntervalMs(long v) { this.intervalMs = v; }
    }

    public String getProvider() { return provider; }
    public void setProvider(String v) { this.provider = v; }
    public String getEndpoint() { return endpoint; }
    public void setEndpoint(String v) { this.endpoint = v; }
    public String getRegion() { return region; }
    public void setRegion(String v) { this.region = v; }
    public String getAccessKey() { return accessKey; }
    public void setAccessKey(String v) { this.accessKey = v; }
    public String getSecretKey() { return secretKey; }
    public void setSecretKey(String v) { this.secretKey = v; }
    public boolean isPathStyle() { return pathStyle; }
    public void setPathStyle(boolean v) { this.pathStyle = v; }
    public int getConnectTimeoutMs() { return connectTimeoutMs; }
    public void setConnectTimeoutMs(int v) { this.connectTimeoutMs = v; }
    public int getReadTimeoutMs() { return readTimeoutMs; }
    public void setReadTimeoutMs(int v) { this.readTimeoutMs = v; }
    public Buckets getBuckets() { return buckets; }
    public void setBuckets(Buckets v) { this.buckets = v; }
    public Image getImage() { return image; }
    public void setImage(Image v) { this.image = v; }
    public Cleanup getCleanup() { return cleanup; }
    public void setCleanup(Cleanup v) { this.cleanup = v; }

    /** Never prints the secret. */
    @Override
    public String toString() {
        return "StorageProperties[provider=" + provider + ", endpoint=" + endpoint + ", region=" + region + "]";
    }
}
