package com.ticketing.checkin.web;

import com.ticketing.checkin.application.port.OfflineAuthorityPort;
import com.ticketing.checkin.application.service.OfflineAuthorityService;
import com.ticketing.checkin.application.service.OfflineSyncService;
import com.ticketing.checkin.application.service.TrustBundleService;
import com.ticketing.checkin.domain.model.OfflineAuthorityState;
import com.ticketing.shared.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /api/checkin/offline/designations: paging contract and 400s (the ADMIN guard is the SecurityConfig matcher on /designations/**). */
class OfflineAuthorityListControllerTest {

    private final OfflineAuthorityService service = mock(OfflineAuthorityService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new OfflineAuthorityController(service, mock(TrustBundleService.class), mock(OfflineSyncService.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void returnsAPageAndClampsTheSize() throws Exception {
        UUID id = UUID.randomUUID();
        var d = new OfflineAuthorityPort.Designation(id, UUID.randomUUID(), UUID.randomUUID(), 1, OfflineAuthorityState.ACTIVE, null,
                Instant.parse("2030-01-01T00:00:00Z"), Instant.parse("2030-01-01T00:01:00Z"), Instant.parse("2030-01-01T00:01:00Z"));
        when(service.list(any(), any(), anyInt(), anyInt())).thenReturn(new OfflineAuthorityPort.DesignationPage(List.of(d), 101));
        mvc.perform(get("/api/checkin/offline/designations").param("size", "500").param("status", "active"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].designationId").value(id.toString()))
                .andExpect(jsonPath("$.content[0].state").value("ACTIVE"))
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.totalElements").value(101))
                .andExpect(jsonPath("$.totalPages").value(2));
        verify(service).list(isNull(), eq(OfflineAuthorityState.ACTIVE), eq(0), eq(100));
    }

    @Test
    void invalidStatusOrPagingIs400() throws Exception {
        mvc.perform(get("/api/checkin/offline/designations").param("status", "BOGUS")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/checkin/offline/designations").param("page", "-1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/checkin/offline/designations").param("size", "0")).andExpect(status().isBadRequest());
        verify(service, never()).list(any(), any(), anyInt(), anyInt());
    }
}
