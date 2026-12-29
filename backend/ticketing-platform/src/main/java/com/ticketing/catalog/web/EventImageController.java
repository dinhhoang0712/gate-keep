package com.ticketing.catalog.web;

import com.ticketing.catalog.application.service.EventImageService;
import com.ticketing.catalog.application.service.ImageNormalizer;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/**
 * Event images. Contract preserved: POST returns {"url": "/api/event-images/{id}"}, GET serves the banner. New: the POST
 * also returns "thumbnailUrl", and GET accepts {@code ?variant=thumbnail}. The browser never sees storage endpoints or credentials.
 * Image URLs are unguessable capability URLs; draft events themselves are only listed to their owner/admin.
 */
@RestController
@RequiredArgsConstructor
public class EventImageController {
    private static final long MAX_BYTES = 5L * 1024 * 1024;
    private final EventImageService images;

    @PostMapping(value = "/api/manage/event-images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, String>> upload(@RequestParam("file") MultipartFile file, Authentication authentication) throws IOException {
        if (file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ảnh phải có dung lượng từ 1 byte đến 5 MB.");
        }
        try {
            UUID id = images.upload(file.getBytes(), file.getOriginalFilename(), actor(authentication)).imageId();
            // 201: every accepted upload creates a NEW image resource (there is no content de-duplication, so no 200 retry case).
            return ResponseEntity.created(java.net.URI.create("/api/event-images/" + id))
                    .body(Map.of("url", "/api/event-images/" + id, "thumbnailUrl", "/api/event-images/" + id + "?variant=thumbnail"));
        } catch (ImageNormalizer.InvalidImageException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chỉ chấp nhận ảnh JPG/PNG hợp lệ, tối đa 20 triệu điểm ảnh.");
        } catch (EventImageService.StorageUnavailableException outage) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Dịch vụ lưu trữ ảnh tạm thời không khả dụng. Vui lòng thử lại sau.");
        }
    }

    @GetMapping("/api/event-images/{id}")
    public ResponseEntity<byte[]> image(@PathVariable UUID id, @RequestParam(name = "variant", required = false) String variant) {
        if (variant != null && !variant.equals("thumbnail") && !variant.equals("banner")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "variant không hợp lệ.");
        }
        try {
            var content = images.read(id, "thumbnail".equals(variant)).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            return ResponseEntity.ok().contentType(MediaType.parseMediaType(content.contentType()))
                    .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(365)).cachePublic().immutable())
                    .header("X-Content-Type-Options", "nosniff").body(content.bytes());
        } catch (EventImageService.StorageUnavailableException outage) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Dịch vụ lưu trữ ảnh tạm thời không khả dụng.");
        }
    }

    private static String actor(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwt) {
            String email = jwt.getToken().getClaimAsString("email");
            if (email != null) return email;
            return jwt.getToken().getSubject();
        }
        return authentication == null ? null : authentication.getName();
    }
}
