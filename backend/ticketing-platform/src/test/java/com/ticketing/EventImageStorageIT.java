package com.ticketing;

import com.ticketing.catalog.application.port.EventImageMetadataPort;
import com.ticketing.catalog.application.service.EventImageService;
import com.ticketing.catalog.application.service.ImageNormalizer;
import com.ticketing.shared.storage.ObjectNotFoundException;
import com.ticketing.shared.storage.ObjectStoragePort;
import com.ticketing.shared.storage.ObjectStorageUnavailableException;
import com.ticketing.shared.storage.RustFsTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Event image storage end to end on real PostgreSQL 16 (Flyway V1..V15) and the pinned RustFS image: upload workflow,
 * metadata, public GET, legacy compatibility, failure compensation, orphan cleanup. No mocked storage unless a failure is injected on purpose.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=false",
        "ticketing.storage.cleanup.enabled=false",
        "ticketing.storage.image.max-pixels=1000000"
})
class EventImageStorageIT {

    static RustFsTestSupport rustfs;

    @BeforeAll
    static void startStorage() throws Exception {
        rustfs = new RustFsTestSupport().start();
    }

    @AfterAll
    static void stopStorage() {
        if (rustfs != null) rustfs.stop();
    }

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry r) throws Exception {
        if (rustfs == null) rustfs = new RustFsTestSupport().start();
        r.add("ticketing.storage.endpoint", rustfs::endpoint);
        r.add("ticketing.storage.access-key", () -> rustfs.appKey);
        r.add("ticketing.storage.secret-key", () -> rustfs.appSecret);
    }

    @Autowired EventImageService service;
    @Autowired EventImageMetadataPort metadata;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @SpyBean ObjectStoragePort storage;

    static byte[] png(int w, int h, boolean alpha) throws Exception {
        var img = new BufferedImage(w, h, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics();
        g.setPaint(new java.awt.GradientPaint(0, 0, new Color(20, 80, 200), w, h, new Color(240, 120, 20)));
        g.fillRect(0, 0, w, h);
        g.dispose();
        var out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    static String sha(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    private long rows() {
        return jdbc.queryForObject("SELECT count(*) FROM event_images", Long.class);
    }

    @Test
    void aSuccessfulUploadIsAuditedAsEventImageUploadedWithoutTheFilenameOrContent() throws Exception {
        var id = service.upload(png(800, 600, false), "private-holiday-photo.png", "organizer@example.com").imageId();
        var rows = jdbc.queryForList("SELECT envelope::text FROM audit_source_event WHERE envelope->>'action' = 'EVENT_IMAGE_UPLOADED' AND envelope->'resource'->>'id' = ?", String.class, id.toString());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).replace("\": ", "\":")).contains("\"outcome\":\"SUCCESS\"").contains("\"status\":\"READY\"")
                .doesNotContain("private-holiday-photo").doesNotContain("organizer@example.com");
    }

    @Test
    void uploadStoresNormalisedBannerAndThumbnailWithVerifiedMetadata() throws Exception {
        var id = service.upload(png(1000, 750, true), "../../etc/Hinh Banner.png", "organizer@example.com").imageId();
        var row = metadata.find(id).orElseThrow();
        assertThat(row.status()).isEqualTo("READY");
        assertThat(row.bucket()).isEqualTo(RustFsTestSupport.MEDIA_BUCKET);
        assertThat(row.objectKey()).isEqualTo("events/" + id + "/banner.jpg");
        assertThat(row.thumbnailObjectKey()).isEqualTo("events/" + id + "/thumbnail.jpg");

        var banner = storage.get(row.bucket(), row.objectKey());
        var thumb = storage.get(row.bucket(), row.thumbnailObjectKey());
        assertThat(banner.contentType()).isEqualTo("image/jpeg");
        assertThat(sha(banner.content())).isEqualTo(row.sha256());
        assertThat(sha(thumb.content())).isEqualTo(row.thumbnailSha256());
        assertThat(banner.content().length).isEqualTo(row.sizeBytes().intValue());
        var b = ImageIO.read(new ByteArrayInputStream(banner.content()));
        var t = ImageIO.read(new ByteArrayInputStream(thumb.content()));
        assertThat(b.getWidth()).isLessThanOrEqualTo(1600);   // never upscaled: 1000 stays 1000
        assertThat(b.getWidth()).isEqualTo(1000);
        assertThat((double) b.getWidth() / b.getHeight()).isEqualTo(1000.0 / 750, org.assertj.core.data.Offset.offset(0.01));
        assertThat(t.getHeight()).isLessThanOrEqualTo(270);
        assertThat(t.getWidth()).isLessThanOrEqualTo(480);
        assertThat((double) t.getWidth() / t.getHeight()).isEqualTo(1000.0 / 750, org.assertj.core.data.Offset.offset(0.02));
        // Original name is informational only: stored sanitised, never part of the object key.
        assertThat(jdbc.queryForObject("SELECT original_filename FROM event_images WHERE image_id=?", String.class, id)).isEqualTo("Hinh Banner.png");
        assertThat(jdbc.queryForObject("SELECT uploaded_by FROM event_images WHERE image_id=?", String.class, id)).isEqualTo("organizer@example.com");
        assertThat(jdbc.queryForObject("SELECT content IS NULL FROM event_images WHERE image_id=?", Boolean.class, id)).isTrue();
    }

    @Test
    void largeImagesAreScaledDownToBannerAndThumbnailBounds() throws Exception {
        var id = service.upload(png(1200, 800, false), "wide.png", "o@example.com").imageId();
        var row = metadata.find(id).orElseThrow();
        var b = ImageIO.read(new ByteArrayInputStream(storage.get(row.bucket(), row.objectKey()).content()));
        var t = ImageIO.read(new ByteArrayInputStream(storage.get(row.bucket(), row.thumbnailObjectKey()).content()));
        assertThat(b.getWidth() <= 1600 && b.getHeight() <= 900).isTrue();
        assertThat(t.getWidth() <= 480 && t.getHeight() <= 270).isTrue();
        assertThat(t.getHeight()).isEqualTo(270);   // 3:2 source: the 270 height is the binding limit
        assertThat(b.getWidth()).isEqualTo(1200);   // not upscaled, not distorted
    }

    @Test
    void publicGetServesBannerAndThumbnailFromObjectStorageWithSecurityHeaders() throws Exception {
        var id = service.upload(png(900, 506, false), "a.png", "o@example.com").imageId();
        var banner = mvc.perform(get("/api/event-images/" + id)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg")).andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn().getResponse().getContentAsByteArray();
        var thumb = mvc.perform(get("/api/event-images/" + id + "?variant=thumbnail")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        var row = metadata.find(id).orElseThrow();
        assertThat(sha(banner)).isEqualTo(row.sha256());
        assertThat(sha(thumb)).isEqualTo(row.thumbnailSha256());
        mvc.perform(get("/api/event-images/" + id + "?variant=evil")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/event-images/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void legacyRowsStayServableAtTheirOriginalUrl() throws Exception {
        UUID legacy = UUID.randomUUID();
        byte[] bytes = png(40, 30, false);
        jdbc.update("INSERT INTO event_images(image_id, content_type, content) VALUES (?, 'image/png', ?)", legacy, bytes);
        var body = mvc.perform(get("/api/event-images/" + legacy)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png")).andReturn().getResponse().getContentAsByteArray();
        assertThat(body).isEqualTo(bytes);
    }

    @Test
    void invalidImagesAreRejectedWithoutAnyWrite() throws Exception {
        long before = rows();
        assertThatThrownBy(() -> service.upload("not an image".getBytes(), "x.png", "o")).isInstanceOf(ImageNormalizer.InvalidImageException.class);
        assertThatThrownBy(() -> service.upload(new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3}, "x.png", "o")).isInstanceOf(ImageNormalizer.InvalidImageException.class);
        // GIF content labelled as PNG: format is checked by decoding, not by the declared type
        var gif = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB), "gif", gif);
        assertThatThrownBy(() -> service.upload(gif.toByteArray(), "x.png", "o")).isInstanceOf(ImageNormalizer.InvalidImageException.class);
        // 1200 x 1000 = 1.2M pixels > the 1M configured for this test class
        assertThatThrownBy(() -> service.upload(png(1200, 1000, false), "huge.png", "o")).isInstanceOf(ImageNormalizer.InvalidImageException.class);
        assertThat(rows()).isEqualTo(before);
    }

    @Test
    void storageOutageFailsTheUploadWithoutAnyFallbackToPostgres() throws Exception {
        long ready = jdbc.queryForObject("SELECT count(*) FROM event_images WHERE status='READY'", Long.class);
        Mockito.doThrow(new ObjectStorageUnavailableException("down", null)).when(storage).put(anyString(), anyString(), any(), anyString(), anyString());
        try {
            assertThatThrownBy(() -> service.upload(png(300, 200, false), "o.png", "o")).isInstanceOf(EventImageService.StorageUnavailableException.class);
        } finally {
            Mockito.reset(storage);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_images WHERE status='READY'", Long.class)).isEqualTo(ready);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_images WHERE status<>'LEGACY' AND content IS NOT NULL", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_images WHERE status='PENDING'", Long.class)).isZero();
    }

    @Test
    void aMetadataFailureAfterTheObjectsAreWrittenIsCompensated() throws Exception {
        EventImageMetadataPort failingOnReady = new EventImageMetadataPort() {
            public void insertPending(UUID i, String b, String k, String t, String f, String u) { metadata.insertPending(i, b, k, t, f, u); }
            public void markReady(UUID i, long s, String h, long ts, String th) { throw new IllegalStateException("database failure"); }
            public void markFailed(UUID i) { metadata.markFailed(i); }
            public java.util.Optional<Record> find(UUID i) { return metadata.find(i); }
            public java.util.Optional<byte[]> findLegacyContent(UUID i) { return metadata.findLegacyContent(i); }
            public java.util.List<Record> findUnfinishedOlderThan(java.time.Instant c, int l) { return metadata.findUnfinishedOlderThan(c, l); }
            public boolean deleteIfUnfinished(UUID i) { return metadata.deleteIfUnfinished(i); }
        };
        var failing = new EventImageService(failingOnReady, storage, new com.ticketing.shared.storage.StorageProperties() {{
            setAccessKey("x"); setSecretKey("y");
        }}, new com.ticketing.support.RecordingAuditPort());
        long before = rows();
        assertThatThrownBy(() -> failing.upload(png(300, 200, false), "o.png", "o")).isInstanceOf(IllegalStateException.class);
        // The row is FAILED (never READY) and both objects were removed again.
        var failed = jdbc.queryForMap("SELECT image_id, bucket, object_key, thumbnail_object_key, status FROM event_images WHERE status='FAILED' ORDER BY created_at DESC LIMIT 1");
        assertThat(rows()).isEqualTo(before + 1);
        assertThat(storage.head((String) failed.get("bucket"), (String) failed.get("object_key"))).isEmpty();
        assertThat(storage.head((String) failed.get("bucket"), (String) failed.get("thumbnail_object_key"))).isEmpty();
        // Cleanup later reclaims the FAILED row.
        jdbc.update("UPDATE event_images SET created_at = now() - interval '3 hours' WHERE image_id = ?", failed.get("image_id"));
        assertThat(service.cleanupAbandonedUploads(Duration.ofHours(1), 10)).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_images WHERE image_id=?", Long.class, failed.get("image_id"))).isZero();
    }

    @Test
    void cleanupReclaimsOnlyOldUnfinishedRowsAndNeverReadyOnes() throws Exception {
        var ready = service.upload(png(200, 120, false), "keep.png", "o").imageId();
        UUID oldPending = UUID.randomUUID();
        UUID freshPending = UUID.randomUUID();
        for (UUID id : new UUID[]{oldPending, freshPending}) {
            metadata.insertPending(id, RustFsTestSupport.MEDIA_BUCKET, "events/" + id + "/banner.jpg", "events/" + id + "/thumbnail.jpg", null, "o");
        }
        byte[] data = {1, 2, 3};
        storage.put(RustFsTestSupport.MEDIA_BUCKET, "events/" + oldPending + "/banner.jpg", data, "image/jpeg", sha(data)); // crash after the first PUT
        jdbc.update("UPDATE event_images SET created_at = now() - interval '5 hours' WHERE image_id IN (?, ?)", oldPending, ready);
        service.cleanupAbandonedUploads(Duration.ofHours(1), 50);
        assertThat(metadata.find(oldPending)).isEmpty();
        assertThat(storage.head(RustFsTestSupport.MEDIA_BUCKET, "events/" + oldPending + "/banner.jpg")).isEmpty();
        assertThat(metadata.find(freshPending)).isPresent();           // too recent: an upload may still be in flight
        assertThat(metadata.find(ready)).isPresent();                  // READY is never reclaimed, however old
        assertThat(storage.head(RustFsTestSupport.MEDIA_BUCKET, "events/" + ready + "/banner.jpg")).isPresent();
    }

    @Test
    void readyMetadataWithAMissingObjectIsNotFoundAndAnOutageIsServiceUnavailable() throws Exception {
        var id = service.upload(png(300, 200, false), "gone.png", "o").imageId();
        var row = metadata.find(id).orElseThrow();
        storage.delete(row.bucket(), row.objectKey());
        mvc.perform(get("/api/event-images/" + id)).andExpect(status().isNotFound());
        assertThatThrownBy(() -> storage.get(row.bucket(), row.objectKey())).isInstanceOf(ObjectNotFoundException.class);

        var other = service.upload(png(300, 200, false), "outage.png", "o").imageId();
        Mockito.doThrow(new ObjectStorageUnavailableException("down", null)).when(storage).get(anyString(), eq("events/" + other + "/banner.jpg"));
        try {
            mvc.perform(get("/api/event-images/" + other)).andExpect(status().isServiceUnavailable());
        } finally {
            Mockito.reset(storage);
        }
    }

    @Test
    void everyUploadGetsItsOwnIdentityEvenForIdenticalContent() throws Exception {
        byte[] same = png(320, 180, false);
        var a = service.upload(same, "same.png", "o").imageId();
        var b = service.upload(same, "same.png", "o").imageId();
        assertThat(a).isNotEqualTo(b);
        assertThat(metadata.find(a).orElseThrow().objectKey()).isNotEqualTo(metadata.find(b).orElseThrow().objectKey());
    }
}
