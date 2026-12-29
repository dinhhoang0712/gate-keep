package com.ticketing.catalog.web;

import com.ticketing.catalog.application.port.GetTicketUseCase;
import com.ticketing.catalog.application.port.ListMyTicketsUseCase;
import com.ticketing.catalog.application.port.ListTicketsForEventUseCase;
import com.ticketing.catalog.application.port.ResendTicketUseCase;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.VoidTicketUseCase;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.shared.config.CorsConfig;
import com.ticketing.shared.config.SecurityConfig;
import com.ticketing.shared.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SEC-02 (BATCH-14): an account that merely registered a guest's email address (pre-hijacking) must not obtain the ticket
 * or its QR. Ownership by email is honoured only once Identity's current authority says the address is verified. The
 * verification flag comes from the CurrentAuthority projection, not from the token claim - the test authority resolves it from the
 * claim only to drive the scenarios.
 */
@WebMvcTest(controllers = TicketController.class)
@TestPropertySource(properties = "ticketing.require-verified-email=true")
@Import({com.ticketing.support.AuditWebTestConfig.class, SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class,
        com.ticketing.shared.web.ManagementAccess.class,
        com.ticketing.shared.web.ratelimit.InMemoryRateLimiter.class,
        com.ticketing.shared.security.CurrentAuthorityTestConfiguration.class})
class GuestTicketOwnershipProofTest {

    @Autowired MockMvc mvc;
    @MockBean ReserveTicketUseCase reserveTicketUseCase;
    @MockBean GetTicketUseCase getTicketUseCase;
    @MockBean ListTicketsForEventUseCase listTicketsForEventUseCase;
    @MockBean VoidTicketUseCase voidTicketUseCase;
    @MockBean ListMyTicketsUseCase listMyTicketsUseCase;
    @MockBean ResendTicketUseCase resendTicketUseCase;
    @MockBean com.ticketing.catalog.application.port.TicketAvailabilityUseCase ticketAvailabilityUseCase;
    @MockBean com.ticketing.catalog.application.port.TicketRepositoryPort ticketRepositoryPort;
    @MockBean com.ticketing.catalog.application.port.TransferTicketUseCase transferTicketUseCase;
    @MockBean com.ticketing.catalog.application.port.TicketEventLookupUseCase ticketEventLookupUseCase;
    @MockBean com.ticketing.shared.application.port.EventAccessPort eventAccessPort;
    @MockBean com.ticketing.catalog.application.port.GetReservationUseCase getReservationUseCase;
    @MockBean com.ticketing.catalog.application.port.BuyerCancelReservationUseCase buyerCancelReservationUseCase;

    private final UUID ticketId = UUID.randomUUID();
    private static final String GUEST = "guest@example.com";
    private static final String TRANSFER_BODY = "{\"toEmail\":\"friend@example.com\",\"holderName\":\"F\"}";

    private static org.springframework.test.web.servlet.request.RequestPostProcessor account(boolean verified) {
        return jwt().jwt(j -> j.subject(GUEST).claim("email_verified", verified));
    }

    @Test
    void anUnverifiedAccountCannotReadTheTicketItsQrOrTheListEvenWithTheGuestsEmail() throws Exception {
        mvc.perform(get("/api/ticket/{id}", ticketId).with(account(false))).andExpect(status().isForbidden());
        mvc.perform(get("/api/my/tickets").with(account(false))).andExpect(status().isForbidden());
        verifyNoInteractions(getTicketUseCase, listMyTicketsUseCase);
    }

    @Test
    void anUnverifiedAccountCannotResendOrTransferATicket() throws Exception {
        mvc.perform(post("/api/ticket/{id}/resend", ticketId).with(account(false))).andExpect(status().isForbidden());
        mvc.perform(post("/api/ticket/{id}/transfer", ticketId).with(account(false))
                        .contentType(MediaType.APPLICATION_JSON).content(TRANSFER_BODY))
                .andExpect(status().isForbidden());
        verifyNoInteractions(resendTicketUseCase, transferTicketUseCase);
    }

    @Test
    void anAbsentEmailVerifiedClaimIsTreatedAsUnverified() throws Exception {
        mvc.perform(get("/api/my/tickets").with(jwt().jwt(j -> j.subject(GUEST)))).andExpect(status().isForbidden());
        verify(listMyTicketsUseCase, never()).listMyTickets(any(), any());
    }

    @Test
    void aVerifiedGuestKeepsEveryRightOverTheirIssuedTicket() throws Exception {
        Ticket t = Ticket.builder().ticketId(ticketId).eventId(UUID.randomUUID()).ownerEmail(GUEST).status(TicketStatus.ISSUED).qrPayload("QR")
                .maxEntries(1).validFrom(Instant.now()).validUntil(Instant.now()).build();
        when(getTicketUseCase.getTicketVisibleTo(eq(ticketId), eq(GUEST), eq(false))).thenReturn(t);
        when(ticketAvailabilityUseCase.availabilityOf(any(Ticket.class))).thenReturn(
                new com.ticketing.catalog.application.port.TicketAvailability(true, true, true, true, null, null, 2, false, false));
        when(listMyTicketsUseCase.listMyTickets(eq(GUEST), any())).thenReturn(new PageImpl<>(List.of()));
        when(transferTicketUseCase.transferTicket(any())).thenReturn(Ticket.builder().ticketId(UUID.randomUUID()).ownerEmail("friend@example.com").build());

        mvc.perform(get("/api/ticket/{id}", ticketId).with(account(true))).andExpect(status().isOk()).andExpect(jsonPath("$.qrPayload").value("QR"));
        mvc.perform(get("/api/my/tickets").with(account(true))).andExpect(status().isOk());
        mvc.perform(post("/api/ticket/{id}/resend", ticketId).with(account(true))).andExpect(status().isAccepted());
        mvc.perform(post("/api/ticket/{id}/transfer", ticketId).with(account(true)).contentType(MediaType.APPLICATION_JSON).content(TRANSFER_BODY))
                .andExpect(status().isOk());
        verify(resendTicketUseCase).resendTicket(ticketId, GUEST, false);
    }

    @Test
    void anAdminIsNotBlockedAndStillNeverGetsAnotherHoldersQr() throws Exception {
        Ticket t = Ticket.builder().ticketId(ticketId).ownerEmail(GUEST).status(TicketStatus.ISSUED).qrPayload("QR").maxEntries(1)
                .validFrom(Instant.now()).validUntil(Instant.now()).build();
        when(getTicketUseCase.getTicketVisibleTo(eq(ticketId), eq("admin@example.com"), eq(true))).thenReturn(t);
        when(ticketAvailabilityUseCase.availabilityOf(any(Ticket.class))).thenReturn(
                new com.ticketing.catalog.application.port.TicketAvailability(true, true, true, true, null, null, 2, false, false));
        mvc.perform(get("/api/ticket/{id}", ticketId)
                        .with(jwt().jwt(j -> j.subject("admin@example.com").claim("roles", List.of("ADMIN"))).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.qrPayload").doesNotExist());
    }
}
