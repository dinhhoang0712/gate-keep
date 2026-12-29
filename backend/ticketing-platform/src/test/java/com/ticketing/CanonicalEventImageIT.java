package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.ticketing.shared.security.CurrentAuthority;
import com.ticketing.shared.security.CurrentAuthorityClient;
import com.ticketing.shared.storage.RustFsTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.util.LinkedMultiValueMap;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Canonical image-upload cases (TC-EVT-09-*, TC-ERR-04) over a real HTTP server (Tomcat multipart limits apply), real
 * PostgreSQL 16 and the pinned RustFS image. Only Identity's authority lookup and JWT signature decoding are substituted.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=false",
        "ticketing.storage.cleanup.enabled=false",
        "ticketing.catalog.banner.allow-local-http=true",
        "spring.servlet.multipart.max-file-size=5MB",
        "spring.servlet.multipart.max-request-size=6MB"
})
class CanonicalEventImageIT {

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

    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired org.springframework.core.env.Environment env;
    @MockBean JwtDecoder jwtDecoder;
    @MockBean CurrentAuthorityClient authority;

    @BeforeEach
    void tokens() {
        when(jwtDecoder.decode("org")).thenReturn(token("org", "owner.a@example.com", "ORGANIZER"));
        when(jwtDecoder.decode("usr")).thenReturn(token("usr", "buyer@example.com", "USER"));
        when(authority.resolve(any(Jwt.class))).thenAnswer(i -> {
            Jwt jwt = i.getArgument(0);
            return new CurrentAuthority("ACTIVE", jwt.getClaimAsStringList("roles"), true);
        });
    }

    static Jwt token(String value, String email, String role) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject(email).claim("email", email)
                .claim("roles", List.of(role)).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(900)).build();
    }

    static byte[] image(String format, int w, int h) throws Exception {
        var img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics();
        g.setPaint(new java.awt.GradientPaint(0, 0, java.awt.Color.BLUE, w, h, java.awt.Color.ORANGE));
        g.fillRect(0, 0, w, h);
        g.dispose();
        var out = new ByteArrayOutputStream();
        assertThat(ImageIO.write(img, format, out)).as(format).isTrue();
        return out.toByteArray();
    }

    ResponseEntity<JsonNode> upload(String bearer, byte[] bytes, String filename) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        if (bearer != null) headers.setBearerAuth(bearer);
        var body = new LinkedMultiValueMap<String, Object>();
        body.add("file", new ByteArrayResource(bytes) {
            @Override public String getFilename() { return filename; }
        });
        return http.exchange("/api/manage/event-images", HttpMethod.POST, new HttpEntity<>(body, headers), JsonNode.class);
    }

    long imageRows() { return db.queryForObject("SELECT count(*) FROM event_images", Long.class); }

    @Test
    void TC_EVT_09_01_uploadedImageIsServedWithSafeHeadersAndUsableAsBanner() throws Exception {
        byte[] png = image("png", 1600, 900);
        var res = upload("org", png, "banner.png");
        assertThat(res.getStatusCode().value()).as("a newly created image resource answers 201 (canonical TC-EVT-09-01)").isEqualTo(201);
        String url = res.getBody().get("url").asText();
        assertThat(res.getHeaders().getLocation()).as("Location of the new resource").hasToString(url);
        assertThat(url).matches("/api/event-images/[0-9a-f-]{36}");
        var served = http.getForEntity(url, byte[].class);
        assertThat(served.getStatusCode().value()).isEqualTo(200);
        assertThat(served.getHeaders().getFirst("X-Content-Type-Options")).isEqualToIgnoringCase("nosniff");
        // Deviation recorded under ADR-B03-10: the stored rendition is re-encoded, so the served type is image/jpeg, not the uploaded image/png.
        assertThat(served.getHeaders().getContentType().toString()).startsWith("image/");
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(served.getBody()))).isNotNull();
        // The returned relative URL can be stored on an event
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth("org");
        h.setContentType(MediaType.APPLICATION_JSON);
        var created = http.exchange("/api/event", HttpMethod.POST, new HttpEntity<>(Map.of("name", "IMG " + UUID.randomUUID(),
                "startsAt", Instant.now().plusSeconds(86400 * 5).toString(), "endsAt", Instant.now().plusSeconds(86400 * 5 + 3600).toString(),
                "bannerUrl", url), h), JsonNode.class);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        assertThat(created.getBody().get("bannerUrl").asText()).isEqualTo(url);
    }

    @Test
    void TC_EVT_09_02_uploadLimitsAndDisguisedFilesAreEnforced() throws Exception {
        long before = imageRows();
        byte[] elf = new byte[2048];
        Arrays.fill(elf, (byte) 7);
        System.arraycopy(new byte[]{0x7f, 'E', 'L', 'F'}, 0, elf, 0, 4);
        assertThat(upload("org", elf, "evil.png").getStatusCode().value()).as("ELF as .png").isEqualTo(400);
        byte[] gif = image("gif", 64, 64);
        assertThat(upload("org", gif, "a.gif").getStatusCode().value()).as("GIF").isEqualTo(400);
        assertThat(upload("org", "RIFF\0\0\0\0WEBPVP8 ".getBytes(), "a.webp").getStatusCode().value()).as("WebP").isEqualTo(400);
        assertThat(upload("org", "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".getBytes(), "a.svg").getStatusCode().value()).as("SVG").isEqualTo(400);
        // 20,000,001 pixels (6,666,667 x 3) is over the limit
        assertThat(upload("org", image("png", 6_666_667, 3), "big.png").getStatusCode().value()).as("20,000,001 px").isEqualTo(400);
        // 5 MiB is the configured servlet multipart limit; the refusal of "limit + 1" is exercised in CanonicalUploadLimitIT
        // (Tomcat aborts the connection of a multi-MiB over-limit body before a client can read the 413, so the mechanism is
        // proven at a small configured limit).
        // src/test/resources/application.properties shadows the production file, so the production values are read from it directly
        String production = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/application.properties"));
        assertThat(production).contains("spring.servlet.multipart.max-file-size=5MB").contains("spring.servlet.multipart.max-request-size=6MB");
        assertThat(env.getProperty("spring.servlet.multipart.max-file-size")).isEqualTo("5MB");
        assertThat(imageRows()).as("no event_images row for any rejected upload").isEqualTo(before);

        // Exactly 5 MiB (valid PNG followed by padding the decoder ignores) is accepted
        byte[] exact = Arrays.copyOf(image("png", 800, 600), 5 * 1024 * 1024);
        assertThat(upload("org", exact, "exact.png").getStatusCode().value()).as("exactly 5 MiB").isEqualTo(201);
        // Exactly 20,000,000 pixels is accepted
        assertThat(upload("org", image("png", 8000, 2500), "max.png").getStatusCode().value()).as("20,000,000 px").isEqualTo(201);
        assertThat(imageRows()).isEqualTo(before + 2);
    }

    @Test
    void TC_EVT_09_03_buyerCannotUploadAndUnsafeSchemesAreNotStored() throws Exception {
        long before = imageRows();
        assertThat(upload("usr", image("png", 64, 64), "a.png").getStatusCode().value()).isEqualTo(403);
        assertThat(imageRows()).isEqualTo(before);
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth("org");
        h.setContentType(MediaType.APPLICATION_JSON);
        var created = http.exchange("/api/event", HttpMethod.POST, new HttpEntity<>(Map.of("name", "JS " + UUID.randomUUID(),
                "startsAt", Instant.now().plusSeconds(86400 * 5).toString(), "endsAt", Instant.now().plusSeconds(86400 * 5 + 3600).toString(),
                "bannerUrl", "javascript:alert(1)"), h), JsonNode.class);
        assertThat(created.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void TC_EVT_09_S4_localHttpBannerIsAcceptedOnlyWhenTheFlagIsOn() throws Exception {
        // flag ON in this context; the default (OFF) rejection is asserted by CanonicalEventApiIT#localHttpBannerIsRejectedByTheDefaultConfiguration
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth("org");
        h.setContentType(MediaType.APPLICATION_JSON);
        var created = http.exchange("/api/event", HttpMethod.POST, new HttpEntity<>(Map.of("name", "LOCAL " + UUID.randomUUID(),
                "startsAt", Instant.now().plusSeconds(86400 * 5).toString(), "endsAt", Instant.now().plusSeconds(86400 * 5 + 3600).toString(),
                "bannerUrl", "http://localhost:8091/api/event-images/" + UUID.randomUUID()), h), JsonNode.class);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        var evil = http.exchange("/api/event", HttpMethod.POST, new HttpEntity<>(Map.of("name", "EVIL " + UUID.randomUUID(),
                "startsAt", Instant.now().plusSeconds(86400 * 5).toString(), "endsAt", Instant.now().plusSeconds(86400 * 5 + 3600).toString(),
                "bannerUrl", "http://evil.example/x.png"), h), JsonNode.class);
        assertThat(evil.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void TC_EVT_09_S6_anonymousUploadIs401AndUnknownImageIs404() throws Exception {
        long before = imageRows();
        assertThat(upload(null, image("png", 64, 64), "a.png").getStatusCode().value()).isEqualTo(401);
        assertThat(http.getForEntity("/api/event-images/" + UUID.randomUUID(), String.class).getStatusCode().value()).isEqualTo(404);
        assertThat(imageRows()).isEqualTo(before);
    }
}
