package com.ticketing.payment.web;

import com.ticketing.payment.application.port.GetAdminPaymentUseCase;
import com.ticketing.shared.config.CorsConfig;
import com.ticketing.shared.config.SecurityConfig;
import com.ticketing.shared.security.CurrentAuthority;
import com.ticketing.shared.security.CurrentAuthorityClient;
import com.ticketing.shared.web.error.GlobalExceptionHandler;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminPaymentController.class)
@Import({com.ticketing.support.AuditWebTestConfig.class, SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class,
        com.ticketing.shared.web.ratelimit.InMemoryRateLimiter.class})
class CurrentAuthoritySecurityTest {

    @Autowired MockMvc mvc;
    @MockBean GetAdminPaymentUseCase payments;
    @MockBean com.ticketing.payment.application.port.AdminPaymentQueryPort adminQuery;
    @MockBean com.ticketing.payment.application.port.FinancialCasePort financialCases;
    @MockBean com.ticketing.payment.application.port.ProviderEventPort providerEvents;
    @MockBean com.ticketing.payment.application.service.AdminFinancialCaseApplicationService caseActions;
    @MockBean CurrentAuthorityClient authorityClient;

    @Test
    void staleJwtAdminRoleIsRejectedBeforePaymentLookup() throws Exception {
        when(authorityClient.resolve(any())).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), true));

        mvc.perform(get("/api/admin/payments/by-reservation/00000000-0000-0000-0000-000000000001")
                        .with(jwt().jwt(j -> j.subject("former-admin@example.test").claim("roles", List.of("ADMIN")))
                                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isForbidden());

        verify(payments, never()).getByReservation(any());
    }

    @Test
    void authorityServiceFailureReturns503BeforePaymentLookup() throws Exception {
        when(authorityClient.resolve(any())).thenThrow(new ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE));

        mvc.perform(get("/api/admin/payments/by-reservation/00000000-0000-0000-0000-000000000001")
                        .with(jwt().jwt(j -> j.subject("admin@example.test").claim("roles", List.of("ADMIN")))
                                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isServiceUnavailable());

        verify(payments, never()).getByReservation(any());
    }
}
