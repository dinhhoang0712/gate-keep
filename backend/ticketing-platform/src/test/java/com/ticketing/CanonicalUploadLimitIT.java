package com.ticketing;

import com.fasterxml.jackson.databind.JsonNode;
import com.ticketing.shared.security.CurrentAuthority;
import com.ticketing.shared.security.CurrentAuthorityClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.util.LinkedMultiValueMap;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * TC-ERR-04: an upload above the servlet multipart limit is a 413 with the ErrorResponse contract and creates nothing.
 * The limit is lowered to 64 KiB so the refusal is read by the client (Tomcat resets the connection of a multi-MiB over-limit
 * body); the production value (5 MiB) is asserted by CanonicalEventImageIT. Real HTTP server and real PostgreSQL.
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.kafka.listener.auto-startup=false",
        "ticketing.storage.cleanup.enabled=false",
        "spring.servlet.multipart.max-file-size=64KB",
        "spring.servlet.multipart.max-request-size=96KB"
})
class CanonicalUploadLimitIT {

    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @MockBean JwtDecoder jwtDecoder;
    @MockBean CurrentAuthorityClient authority;

    @BeforeEach
    void tokens() {
        when(jwtDecoder.decode("org")).thenReturn(Jwt.withTokenValue("org").header("alg", "RS256").subject("owner.a@example.com")
                .claim("email", "owner.a@example.com").claim("roles", List.of("ORGANIZER")).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(900)).build());
        when(authority.resolve(any(Jwt.class))).thenAnswer(i -> new CurrentAuthority("ACTIVE", ((Jwt) i.getArgument(0)).getClaimAsStringList("roles"), true));
    }

    private org.springframework.http.ResponseEntity<JsonNode> upload(int bytes) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.setBearerAuth("org");
        var body = new LinkedMultiValueMap<String, Object>();
        body.add("file", new ByteArrayResource(new byte[bytes]) {
            @Override public String getFilename() { return "big.png"; }
        });
        return http.exchange("/api/manage/event-images", HttpMethod.POST, new HttpEntity<>(body, headers), JsonNode.class);
    }

    @Test
    void TC_ERR_04_oversizedUploadIs413WithTheErrorContractAndCreatesNothing() {
        long before = db.queryForObject("SELECT count(*) FROM event_images", Long.class);
        var res = upload(64 * 1024 + 1);
        assertThat(res.getStatusCode().value()).isEqualTo(413);
        JsonNode body = res.getBody();
        assertThat(body.get("status").asInt()).isEqualTo(413);
        assertThat(body.get("error").asText()).isNotBlank();
        assertThat(body.get("message").asText()).isNotBlank();
        assertThat(body.has("timestamp")).isTrue();
        assertThat(db.queryForObject("SELECT count(*) FROM event_images", Long.class)).isEqualTo(before);
        // at the limit the request is accepted by the multipart layer (the bytes are then rejected as "not an image", never as too large)
        assertThat(upload(64 * 1024).getStatusCode().value()).isEqualTo(400);
    }
}
