package com.ticketing;

import com.ticketing.checkin.application.port.RegisteredDevice;
import com.ticketing.support.AdmissionITSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** F7-11: the scan rate limit is configuration-driven, keyed by the hashed credential and the IP, and 429 carries Retry-After. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "ticketing.rate-limit.checkin-device-per-window=4",
        "ticketing.rate-limit.checkin-ip-per-window=1000",
        "ticketing.rate-limit.window-seconds=60",
        "ticketing.rate-limit.trust-forwarded-for=false"
})
class Batch07RateLimitIT extends AdmissionITSupport {

    @Autowired MockMvc mvc;

    private int scanStatus(String key, String remote) throws Exception {
        String body = "{\"qrPayload\":\"x.y.z\",\"idempotencyKey\":\"" + UUID.randomUUID() + "\",\"clientCheckinAt\":\"" + Instant.now() + "\"}";
        return mvc.perform(post("/api/checkin").with(r -> { r.setRemoteAddr(remote); return r; }).contentType(MediaType.APPLICATION_JSON).header("X-Device-Key", key).content(body))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void theDeviceBudgetIsEnforcedPerCredentialAndCarriesRetryAfter() throws Exception {
        RegisteredDevice a = device(null), b = device(null);
        for (int i = 0; i < 4; i++) assertThat(scanStatus(a.plaintextApiKey(), "10.7.0.1")).isEqualTo(200);
        var blocked = mvc.perform(post("/api/checkin").with(r -> { r.setRemoteAddr("10.7.0.1"); return r; }).contentType(MediaType.APPLICATION_JSON)
                .header("X-Device-Key", a.plaintextApiKey()).content("{\"qrPayload\":\"x.y.z\",\"idempotencyKey\":\"" + UUID.randomUUID() + "\",\"clientCheckinAt\":\"" + Instant.now() + "\"}")).andReturn().getResponse();
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader("Retry-After")).isNotBlank();
        assertThat(blocked.getContentAsString()).contains("RATE_LIMITED").doesNotContain(a.plaintextApiKey());
        // another credential from the same IP is independent of the first one's exhausted budget
        assertThat(scanStatus(b.plaintextApiKey(), "10.7.0.1")).isEqualTo(200);
        // the device read endpoints draw on the same credential budget
        assertThat(mvc.perform(get("/api/checkin/device/session").with(r -> { r.setRemoteAddr("10.7.0.1"); return r; }).header("X-Device-Key", a.plaintextApiKey()))
                .andReturn().getResponse().getStatus()).isEqualTo(429);
        // nothing was admitted or stored for the blocked attempts
        assertThat(count("SELECT count(*) FROM checkin_records WHERE device_id = ?", a.device().getDeviceId())).isEqualTo(4);
    }
}
