package com.ticketing.identity.web;

import com.ticketing.identity.application.port.GetUserByIdUseCase;
import com.ticketing.identity.application.port.ListUsersUseCase;
import com.ticketing.identity.application.port.UpdateUserRolesUseCase;
import com.ticketing.identity.application.port.UpdateUserStatusUseCase;
import com.ticketing.identity.domain.model.UserStatus;
import com.ticketing.identity.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /api/user/admin/users query filters: default path unchanged, filters routed to search, invalid role/status are 400. */
class AdminUserControllerListTest {

    private final ListUsersUseCase list = mock(ListUsersUseCase.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        when(list.list(any())).thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));
        when(list.search(any(), any(), any(), any())).thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));
        mvc = MockMvcBuilders.standaloneSetup(new AdminUserController(list, mock(GetUserByIdUseCase.class),
                        mock(UpdateUserStatusUseCase.class), mock(UpdateUserRolesUseCase.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build();
    }

    @Test
    void withoutFiltersTheLegacyListPathIsUsed() throws Exception {
        mvc.perform(get("/api/user/admin/users")).andExpect(status().isOk());
        verify(list).list(any(Pageable.class));
        verify(list, never()).search(any(), any(), any(), any());
    }

    @Test
    void filtersAreNormalisedAndPassedToSearch() throws Exception {
        mvc.perform(get("/api/user/admin/users").param("q", "ann").param("role", "organizer").param("status", "locked")
                .param("size", "500")).andExpect(status().isOk());
        verify(list).search(eq("ann"), eq("ORGANIZER"), eq(UserStatus.LOCKED), eq(PageRequest.of(0, 100, org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Order.desc("createdAt"), org.springframework.data.domain.Sort.Order.desc("id")))));
        verify(list, never()).list(any());
    }

    @Test
    void invalidRoleOrStatusIs400() throws Exception {
        mvc.perform(get("/api/user/admin/users").param("role", "ROOT")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/user/admin/users").param("status", "DELETED")).andExpect(status().isBadRequest());
        verify(list, never()).search(any(), any(), any(), any());
        verify(list, never()).list(any());
    }

    @Test
    void theDefaultOrderIsNewestFirstWithIdAsTieBreaker() throws Exception {
        mvc.perform(get("/api/user/admin/users")).andExpect(status().isOk());
        verify(list).list(eq(PageRequest.of(0, 20, org.springframework.data.domain.Sort.by(
                org.springframework.data.domain.Sort.Order.desc("createdAt"), org.springframework.data.domain.Sort.Order.desc("id")))));
    }

    @Test
    void sortOldestAndEmailAreAccepted() throws Exception {
        mvc.perform(get("/api/user/admin/users").param("sort", "oldest")).andExpect(status().isOk());
        verify(list).list(eq(PageRequest.of(0, 20, org.springframework.data.domain.Sort.by(
                org.springframework.data.domain.Sort.Order.asc("createdAt"), org.springframework.data.domain.Sort.Order.asc("id")))));
        mvc.perform(get("/api/user/admin/users").param("sort", "EMAIL")).andExpect(status().isOk());
        verify(list).list(eq(PageRequest.of(0, 20, org.springframework.data.domain.Sort.by(
                org.springframework.data.domain.Sort.Order.asc("email"), org.springframework.data.domain.Sort.Order.asc("id")))));
    }

    @Test
    void anUnknownSortIs400AndNothingIsQueried() throws Exception {
        mvc.perform(get("/api/user/admin/users").param("sort", "password")).andExpect(status().isBadRequest());
        verify(list, never()).list(any());
        verify(list, never()).search(any(), any(), any(), any());
    }
}
