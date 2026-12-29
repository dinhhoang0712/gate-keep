package com.ticketing.catalog.web;

import com.ticketing.reporting.application.EventAnalyticsService;
import com.ticketing.reporting.web.EventAnalyticsController;
import com.ticketing.shared.config.CorsConfig;
import com.ticketing.shared.config.SecurityConfig;
import com.ticketing.shared.web.ManagementAccess;
import com.ticketing.shared.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {EventImageController.class, EventAnalyticsController.class})
@Import({com.ticketing.support.AuditWebTestConfig.class, SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class,
        com.ticketing.shared.web.ratelimit.InMemoryRateLimiter.class,
        com.ticketing.shared.security.CurrentAuthorityTestConfiguration.class})
class EventExtrasSecurityTest {
    @Autowired MockMvc mvc;
    @MockBean com.ticketing.catalog.application.service.EventImageService images;
    @MockBean ManagementAccess access;
    @MockBean EventAnalyticsService analytics;

    @Test
    void imageUploadRequiresManagementRoleEvenForValidFiles() throws Exception {
        var file = new MockMultipartFile("file", "banner.png", "image/png", new byte[]{1});
        mvc.perform(multipart("/api/manage/event-images").file(file)).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/manage/event-images").file(file).with(jwt().jwt(j -> j.claim("roles", java.util.List.of("USER"))).authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(images);
    }

    @Test
    void storesOnlyDecodedPngOrJpegAndRejectsDisguisedFiles() throws Exception {
        UUID stored = UUID.randomUUID();
        when(images.upload(any(byte[].class), any(), any())).thenAnswer(call -> {
            byte[] data = call.getArgument(0);
            if (data.length < 20) throw new com.ticketing.catalog.application.service.ImageNormalizer.InvalidImageException("bad", null);
            return new com.ticketing.catalog.application.service.EventImageService.Uploaded(stored);
        });
        mvc.perform(multipart("/api/manage/event-images").file(new MockMultipartFile("file", "fake.png", "image/png", "bad".getBytes()))
                .with(jwt().jwt(j -> j.claim("roles", java.util.List.of("ORGANIZER"))).authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER")))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("JPG/PNG")));
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "PNG", bytes);
        mvc.perform(multipart("/api/manage/event-images").file(new MockMultipartFile("file", "banner.png", "image/png", bytes.toByteArray()))
                .with(jwt().jwt(j -> j.claim("roles", java.util.List.of("ORGANIZER"))).authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.url").value("/api/event-images/" + stored))
                .andExpect(jsonPath("$.thumbnailUrl").value("/api/event-images/" + stored + "?variant=thumbnail"));
    }

    @Test
    void analyticsRequiresAnAuthorizedEventOwner() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(get("/api/manage/events/" + id + "/analytics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/manage/events/" + id + "/analytics").with(jwt().jwt(j -> j.claim("roles", java.util.List.of("USER"))).authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden());
        doThrow(new com.ticketing.catalog.domain.exception.EventNotFoundException(id))
                .when(access).assertCanManage(eq(id), any(), any());
        mvc.perform(get("/api/manage/events/" + id + "/analytics").with(jwt().jwt(j -> j.claim("roles", java.util.List.of("ORGANIZER"))).authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isNotFound());
        verifyNoInteractions(analytics);
    }

    @Test
    void publicViewRecordingDoesNotExposeManagementAnalytics() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/api/event/" + id + "/views")).andExpect(status().isNoContent());
        verify(analytics).recordView(id, null);
    }

    @Test
    void viewIdInTheBodyIsPassedToTheService_andAnInvalidOneIsA400() throws Exception {
        UUID id = UUID.randomUUID(), view = UUID.randomUUID();
        mvc.perform(post("/api/event/" + id + "/views").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"viewId\":\"" + view + "\"}")).andExpect(status().isNoContent());
        verify(analytics).recordView(id, view);
        mvc.perform(post("/api/event/" + id + "/views").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"viewId\":\"not-a-uuid\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/event/not-a-uuid/views")).andExpect(status().isBadRequest());
    }
}
