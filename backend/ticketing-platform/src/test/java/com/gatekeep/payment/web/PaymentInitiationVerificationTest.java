package com.gatekeep.payment.web;

import com.gatekeep.payment.application.port.CreatePaymentRequestCommand;
import com.gatekeep.payment.application.port.CreatePaymentRequestUseCase;
import com.gatekeep.payment.domain.exception.PaymentEmailNotVerifiedException;
import com.gatekeep.payment.domain.model.PaymentRequest;
import com.gatekeep.payment.domain.model.PaymentStatus;
import com.gatekeep.shared.config.CorsConfig;
import com.gatekeep.shared.config.SecurityConfig;
import com.gatekeep.shared.security.CurrentAuthority;
import com.gatekeep.shared.security.CurrentAuthorityClient;
import com.gatekeep.shared.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Payment initiation gate (GAP-PAY-002): current authority decides; the use case receives the CURRENT verification state. */
@WebMvcTest(value = PaymentController.class, properties = "ticketing.require-verified-email=true")
@Import({com.gatekeep.support.AuditWebTestConfig.class, SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class,
        com.gatekeep.shared.web.ratelimit.InMemoryRateLimiter.class})
class PaymentInitiationVerificationTest {

    @Autowired MockMvc mvc;
    @MockBean CreatePaymentRequestUseCase createPayment;
    @MockBean com.gatekeep.payment.application.port.OnlinePaymentUseCase online;
    @MockBean CurrentAuthorityClient authorityClient;
    @MockBean com.gatekeep.payment.application.service.GetBuyerPaymentApplicationService buyerPayments;
    @MockBean com.gatekeep.payment.application.service.PaymentCapabilities paymentCapabilities;

    private static final UUID RESERVATION = UUID.randomUUID();
    private static final String BODY = "{\"reservationId\":\"" + RESERVATION + "\"}";

    /** The JWT snapshot claims verified=true so a stale token is distinguishable from the current authority. */
    private static RequestPostProcessor buyer() {
        return jwt().jwt(j -> j.subject("buyer@example.test").claim("roles", List.of("USER")).claim("email_verified", true))
                .authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }


    private org.springframework.test.web.servlet.ResultActions pay() throws Exception {
        return mvc.perform(post("/api/payment/requests").with(buyer()).contentType(MediaType.APPLICATION_JSON).content(BODY));
    }

    @Test
    void currentlyVerifiedOwnerReachesTheUseCaseWithVerifiedTrue() throws Exception {
        when(authorityClient.resolve(any())).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), true));
        when(createPayment.createPaymentRequest(any())).thenReturn(PaymentRequest.builder().paymentRequestId(UUID.randomUUID())
                .reservationId(RESERVATION).amountCents(5000).status(PaymentStatus.COMPLETED).build());
        pay().andExpect(status().isCreated());
        ArgumentCaptor<CreatePaymentRequestCommand> c = ArgumentCaptor.forClass(CreatePaymentRequestCommand.class);
        verify(createPayment).createPaymentRequest(c.capture());
        assertThat(c.getValue().emailVerified()).isTrue();
        assertThat(c.getValue().requesterEmail()).isEqualTo("buyer@example.test");
    }

    @Test
    void staleVerifiedJwtClaimDoesNotOverrideCurrentUnverifiedAuthority() throws Exception {
        when(authorityClient.resolve(any())).thenReturn(new CurrentAuthority("ACTIVE", List.of("USER"), false));
        when(createPayment.createPaymentRequest(any())).thenThrow(new PaymentEmailNotVerifiedException());
        pay().andExpect(status().isForbidden());
        ArgumentCaptor<CreatePaymentRequestCommand> c = ArgumentCaptor.forClass(CreatePaymentRequestCommand.class);
        verify(createPayment).createPaymentRequest(c.capture());
        assertThat(c.getValue().emailVerified()).isFalse();            // the use case decides new-vs-recovery
    }

    @Test
    void lockedAccountWithOldJwtIsRejectedBeforeTheUseCase() throws Exception {
        when(authorityClient.resolve(any())).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is unavailable"));
        pay().andExpect(status().isForbidden());
        verifyNoInteractions(createPayment);
    }

    @Test
    void authorityOutageFailsClosedWith503BeforeTheUseCase() throws Exception {
        when(authorityClient.resolve(any())).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        pay().andExpect(status().isServiceUnavailable());
        verifyNoInteractions(createPayment);
    }
}
