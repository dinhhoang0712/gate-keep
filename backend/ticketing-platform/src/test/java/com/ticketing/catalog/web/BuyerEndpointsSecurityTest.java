package com.ticketing.catalog.web;

import com.ticketing.catalog.application.port.GetTicketUseCase;
import com.ticketing.catalog.application.port.ListMyTicketsUseCase;
import com.ticketing.catalog.application.port.ListTicketsForEventUseCase;
import com.ticketing.catalog.application.port.ReservationResult;
import com.ticketing.catalog.application.port.ResendTicketUseCase;
import com.ticketing.catalog.application.port.ReserveTicketCommand;
import com.ticketing.catalog.application.port.ReserveTicketUseCase;
import com.ticketing.catalog.application.port.VoidTicketUseCase;
import com.ticketing.catalog.domain.exception.TicketNotFoundException;
import com.ticketing.catalog.domain.model.Ticket;
import com.ticketing.catalog.domain.model.TicketStatus;
import com.ticketing.payment.application.port.CreatePaymentRequestCommand;
import com.ticketing.payment.application.port.CreatePaymentRequestUseCase;
import com.ticketing.payment.domain.model.PaymentRequest;
import com.ticketing.payment.domain.model.PaymentStatus;
import com.ticketing.payment.web.PaymentController;
import com.ticketing.shared.config.CorsConfig;
import com.ticketing.shared.config.SecurityConfig;
import com.ticketing.shared.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The real security filter chain over the real controllers (use cases mocked): proves who can call
 * what at the HTTP boundary - the part unit tests of the use cases cannot see. Identity must come
 * from the validated JWT, never from anything the client sends.
 */
@WebMvcTest(controllers = {TicketController.class, PaymentController.class})
@Import({com.ticketing.support.AuditWebTestConfig.class, SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class,
        com.ticketing.shared.web.ManagementAccess.class,
        com.ticketing.shared.web.ratelimit.InMemoryRateLimiter.class,
        com.ticketing.shared.security.CurrentAuthorityTestConfiguration.class})
class BuyerEndpointsSecurityTest {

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
    @MockBean CreatePaymentRequestUseCase createPaymentRequestUseCase;
    @MockBean com.ticketing.payment.application.service.GetBuyerPaymentApplicationService buyerPayments;
    @MockBean com.ticketing.payment.application.service.PaymentCapabilities paymentCapabilities;
    @MockBean com.ticketing.catalog.application.port.GetReservationUseCase getReservationUseCase;
    @MockBean com.ticketing.catalog.application.port.BuyerCancelReservationUseCase buyerCancelReservationUseCase;

    private final UUID ticketTypeId = UUID.randomUUID();
    private final UUID ticketId = UUID.randomUUID();
    private static final String RESERVE_BODY = "{\"quantity\":1,\"holderName\":\"A\",\"holderEmail\":\"a@example.com\"}";

    @Test
    void anonymousCallersCannotReservePayReadOrListTickets() throws Exception {
        mvc.perform(post("/api/ticket-types/{id}/reservations", ticketTypeId).contentType(MediaType.APPLICATION_JSON).content(RESERVE_BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/payment/requests").contentType(MediaType.APPLICATION_JSON).content("{\"reservationId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/ticket/{id}", ticketId)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/my/tickets")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/ticket/{id}/resend", ticketId)).andExpect(status().isUnauthorized());
        verify(reserveTicketUseCase, never()).reserveTickets(any());
    }

    @Test
    void theTicketOwnerIsTheJwtSubjectNotAnythingInTheBody() throws Exception {
        when(reserveTicketUseCase.reserveTickets(any())).thenReturn(new ReservationResult(UUID.randomUUID(), List.of()));

        mvc.perform(post("/api/ticket-types/{id}/reservations", ticketTypeId)
                        .with(jwt().jwt(j -> j.subject("Buyer@Example.com")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1,\"holderName\":\"A\",\"holderEmail\":\"a@example.com\",\"ownerEmail\":\"victim@example.com\"}"))
                .andExpect(status().isCreated());

        ArgumentCaptor<ReserveTicketCommand> captor = ArgumentCaptor.forClass(ReserveTicketCommand.class);
        verify(reserveTicketUseCase).reserveTickets(captor.capture());
        assertThat(captor.getValue().ownerEmail()).isEqualTo("buyer@example.com");
    }

    @Test
    void paymentIsAttributedToTheCallerSoOthersCannotPayForOrReadYourReservation() throws Exception {
        UUID reservationId = UUID.randomUUID();
        when(createPaymentRequestUseCase.createPaymentRequest(any())).thenReturn(PaymentRequest.builder()
                .paymentRequestId(UUID.randomUUID()).reservationId(reservationId).amountCents(1000)
                .status(PaymentStatus.COMPLETED).createdAt(Instant.now()).build());

        mvc.perform(post("/api/payment/requests").with(jwt().jwt(j -> j.subject("buyer@example.com")))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reservationId\":\"" + reservationId + "\"}"))
                .andExpect(status().isCreated());

        ArgumentCaptor<CreatePaymentRequestCommand> captor = ArgumentCaptor.forClass(CreatePaymentRequestCommand.class);
        verify(createPaymentRequestUseCase).createPaymentRequest(captor.capture());
        assertThat(captor.getValue().requesterEmail()).isEqualTo("buyer@example.com");
    }

    @Test
    void someoneElsesTicketIsA404NotA403() throws Exception {
        when(getTicketUseCase.getTicketVisibleTo(eq(ticketId), eq("attacker@example.com"), eq(false)))
                .thenThrow(new TicketNotFoundException(ticketId));

        mvc.perform(get("/api/ticket/{id}", ticketId).with(jwt().jwt(j -> j.subject("attacker@example.com"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void anAdminIsRecognisedFromTheRolesClaimAuthority() throws Exception {
        when(getTicketUseCase.getTicketVisibleTo(eq(ticketId), eq("admin@example.com"), eq(true)))
                .thenReturn(Ticket.builder().ticketId(ticketId).status(TicketStatus.ISSUED).validFrom(Instant.now()).validUntil(Instant.now()).build());

        mvc.perform(get("/api/ticket/{id}", ticketId)
                        .with(jwt().jwt(j -> j.subject("admin@example.com").claim("roles", List.of("ADMIN"))).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ISSUED"));
    }

    @Test
    void myTicketsAreQueriedByTheCallerAndResendIsAccepted() throws Exception {
        when(listMyTicketsUseCase.listMyTickets(eq("buyer@example.com"), any())).thenReturn(new PageImpl<>(List.of()));

        mvc.perform(get("/api/my/tickets").with(jwt().jwt(j -> j.subject("Buyer@example.com")))).andExpect(status().isOk());
        mvc.perform(post("/api/ticket/{id}/resend", ticketId).with(jwt().jwt(j -> j.subject("buyer@example.com"))))
                .andExpect(status().isAccepted());

        verify(resendTicketUseCase).resendTicket(ticketId, "buyer@example.com", false);
    }

    @Test
    void myTicketsCarryTheEventSummaryEvenForACancelledEventResolvedInOneLookup() throws Exception {
        UUID cancelledEvent = UUID.randomUUID(), unknownEvent = UUID.randomUUID();
        var t1 = Ticket.builder().ticketId(UUID.randomUUID()).eventId(cancelledEvent).ownerEmail("buyer@example.com").status(TicketStatus.ISSUED)
                .validFrom(Instant.now()).validUntil(Instant.now()).build();
        var t2 = Ticket.builder().ticketId(UUID.randomUUID()).eventId(cancelledEvent).ownerEmail("buyer@example.com").status(TicketStatus.ISSUED)
                .validFrom(Instant.now()).validUntil(Instant.now()).build();
        var t3 = Ticket.builder().ticketId(UUID.randomUUID()).eventId(unknownEvent).ownerEmail("buyer@example.com").status(TicketStatus.ISSUED)
                .validFrom(Instant.now()).validUntil(Instant.now()).build();
        when(listMyTicketsUseCase.listMyTickets(eq("buyer@example.com"), any())).thenReturn(new PageImpl<>(List.of(t1, t2, t3)));
        when(ticketEventLookupUseCase.eventsOf(any())).thenReturn(java.util.Map.of(cancelledEvent, com.ticketing.catalog.domain.model.Event.builder()
                .eventId(cancelledEvent).name("Gala").venue("Hall").status(com.ticketing.catalog.domain.model.EventStatus.CANCELLED)
                .startsAt(Instant.parse("2020-01-01T00:00:00Z")).endsAt(Instant.parse("2020-01-01T02:00:00Z"))
                .organizerId("org@example.com").cancelReason("private").build()));

        mvc.perform(get("/api/my/tickets").with(jwt().jwt(j -> j.subject("buyer@example.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].event.name").value("Gala"))
                .andExpect(jsonPath("$.content[0].event.status").value("CANCELLED"))
                .andExpect(jsonPath("$.content[1].event.eventId").value(cancelledEvent.toString()))
                .andExpect(jsonPath("$.content[2].event").doesNotExist())
                .andExpect(jsonPath("$.content[0].event.organizerId").doesNotExist())
                .andExpect(jsonPath("$.content[0].event.cancelReason").doesNotExist());
        // three tickets on two events: ONE lookup for the page, never one per ticket
        verify(ticketEventLookupUseCase, org.mockito.Mockito.times(1)).eventsOf(any());
    }

    @Test
    void theTicketDetailAttachesTheEventForTheOwner() throws Exception {
        UUID eventId = UUID.randomUUID();
        when(getTicketUseCase.getTicketVisibleTo(eq(ticketId), eq("buyer@example.com"), eq(false)))
                .thenReturn(Ticket.builder().ticketId(ticketId).eventId(eventId).ownerEmail("buyer@example.com").status(TicketStatus.ISSUED)
                        .validFrom(Instant.now()).validUntil(Instant.now()).build());
        when(ticketEventLookupUseCase.eventsOf(any())).thenReturn(java.util.Map.of(eventId, com.ticketing.catalog.domain.model.Event.builder()
                .eventId(eventId).name("Gala").venue("Hall").status(com.ticketing.catalog.domain.model.EventStatus.PUBLISHED)
                .startsAt(Instant.now()).endsAt(Instant.now()).build()));

        mvc.perform(get("/api/ticket/{id}", ticketId).with(jwt().jwt(j -> j.subject("buyer@example.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.event.name").value("Gala"));
    }

    @Test
    void aBuyerCannotUseAdminOnlyEndpoints() throws Exception {
        mvc.perform(get("/api/event/{id}/tickets", UUID.randomUUID()).with(jwt().jwt(j -> j.subject("buyer@example.com"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void transferRequiresLoginAndUsesTheJwtSubjectAsTheSender() throws Exception {
        String body = "{\"toEmail\":\"friend@example.com\",\"holderName\":\"F\"}";
        mvc.perform(post("/api/ticket/{id}/transfer", ticketId).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        Ticket created = Ticket.builder().ticketId(UUID.randomUUID()).ownerEmail("friend@example.com").build();
        when(transferTicketUseCase.transferTicket(any())).thenReturn(created);
        mvc.perform(post("/api/ticket/{id}/transfer", ticketId).contentType(MediaType.APPLICATION_JSON).content(body)
                        .with(jwt().jwt(j -> j.subject("Sender@Example.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newTicketId").value(created.getTicketId().toString()))
                .andExpect(jsonPath("$.qrPayload").doesNotExist()); // the new QR is the recipient's, never echoed
        var captor = ArgumentCaptor.forClass(com.ticketing.catalog.application.port.TransferTicketCommand.class);
        verify(transferTicketUseCase).transferTicket(captor.capture());
        assertThat(captor.getValue().requesterEmail()).isEqualTo("sender@example.com");
    }

    @Test
    void transferRejectsAnInvalidRecipientEmail() throws Exception {
        mvc.perform(post("/api/ticket/{id}/transfer", ticketId).contentType(MediaType.APPLICATION_JSON).content("{\"toEmail\":\"not-an-email\"}")
                        .with(jwt().jwt(j -> j.subject("sender@example.com"))))
                .andExpect(status().isBadRequest());
        verify(transferTicketUseCase, never()).transferTicket(any());
    }

    @Test
    void reservationDetailAndBuyerCancelNeedALoginAndActAsTheJwtSubjectEvenForAdmins() throws Exception {
        UUID reservationId = UUID.randomUUID();
        mvc.perform(get("/api/reservations/{id}", reservationId)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/reservations/{id}/cancel", reservationId)).andExpect(status().isUnauthorized());

        mvc.perform(post("/api/reservations/{id}/cancel", reservationId)
                        .with(jwt().jwt(j -> j.subject("Admin@Example.com")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isNoContent());
        // ADMIN is just another caller: the use case is asked on behalf of the admin's own account, so a foreign hold is a 404
        verify(buyerCancelReservationUseCase).cancel(reservationId, "admin@example.com");
    }

    @Test
    void cancelAndDetailMapDomainOutcomesToTheApprovedStatusCodes() throws Exception {
        UUID reservationId = UUID.randomUUID();
        org.mockito.Mockito.doThrow(new com.ticketing.catalog.domain.exception.ReservationNotFoundException(reservationId))
                .when(buyerCancelReservationUseCase).cancel(any(), eq("stranger@example.com"));
        org.mockito.Mockito.doThrow(new com.ticketing.catalog.domain.exception.ReservationNotCancellableException(reservationId, "paid"))
                .when(buyerCancelReservationUseCase).cancel(any(), eq("payer@example.com"));
        org.mockito.Mockito.doThrow(new org.springframework.dao.CannotAcquireLockException("lock timeout"))
                .when(buyerCancelReservationUseCase).cancel(any(), eq("busy@example.com"));

        mvc.perform(post("/api/reservations/{id}/cancel", reservationId).with(jwt().jwt(j -> j.subject("stranger@example.com"))))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/reservations/{id}/cancel", reservationId).with(jwt().jwt(j -> j.subject("payer@example.com"))))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/reservations/{id}/cancel", reservationId).with(jwt().jwt(j -> j.subject("busy@example.com"))))
                .andExpect(status().isServiceUnavailable());
    }

    /** TC-TKT-07-01 / 07-02 / 07-03: paged manager list, never a credential, other organizer is a 404. */
    @Test
    void theEventTicketListIsPagedNeverCarriesAQrAndAnOtherOrganizerGetsA404() throws Exception {
        UUID eventId = UUID.randomUUID();
        Ticket issued = Ticket.builder().ticketId(UUID.randomUUID()).eventId(eventId).status(TicketStatus.ISSUED).qrPayload("SECRET-QR")
                .validFrom(Instant.now()).validUntil(Instant.now()).build();
        Ticket transferred = Ticket.builder().ticketId(UUID.randomUUID()).eventId(eventId).status(TicketStatus.TRANSFERRED).qrPayload("OLD-QR")
                .validFrom(Instant.now()).validUntil(Instant.now()).build();
        var capturedPage = org.mockito.ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);
        when(listTicketsForEventUseCase.listTicketsForEvent(eq(eventId), capturedPage.capture()))
                .thenReturn(new PageImpl<>(List.of(issued, transferred), org.springframework.data.domain.PageRequest.of(1, 2), 21));
        when(ticketAvailabilityUseCase.availabilityOf(org.mockito.ArgumentMatchers.<List<Ticket>>any())).thenReturn(java.util.Map.of(
                issued.getTicketId(), new com.ticketing.catalog.application.port.TicketAvailability(true, true, true, true, null, null, 2, false, false)));

        mvc.perform(get("/api/event/{id}/tickets?page=1&size=2", eventId)
                        .with(jwt().jwt(j -> j.subject("organizer@example.com").claim("roles", List.of("ORGANIZER"))).authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(21))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].qrPayload").doesNotExist())
                .andExpect(jsonPath("$.content[1].qrPayload").doesNotExist())
                .andExpect(jsonPath("$.content[1].status").value("TRANSFERRED"));
        org.assertj.core.api.Assertions.assertThat(capturedPage.getValue().getPageNumber()).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(capturedPage.getValue().getPageSize()).isEqualTo(2);

        org.mockito.Mockito.doThrow(new com.ticketing.catalog.domain.exception.EventNotFoundException(eventId))
                .when(eventAccessPort).assertCanManage(eq(eventId), any());
        mvc.perform(get("/api/event/{id}/tickets", eventId)
                        .with(jwt().jwt(j -> j.subject("other@example.com").claim("roles", List.of("ORGANIZER"))).authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"))))
                .andExpect(status().isNotFound());
    }

    /** TC-TKT-03-S4: an eligible ISSUED ticket keeps every pre-existing response field (additive contract). */
    @Test
    void anEligibleIssuedTicketKeepsEveryLegacyFieldAndAddsTheCapabilityFields() throws Exception {
        Ticket t = Ticket.builder().ticketId(ticketId).ticketTypeId(UUID.randomUUID()).eventId(UUID.randomUUID()).ownerEmail("buyer@example.com")
                .holderName("H").holderEmail("h@example.com").status(TicketStatus.ISSUED).qrPayload("QR").source("PURCHASE").maxEntries(1)
                .transferCount(0).priceCents(100L).validFrom(Instant.now()).validUntil(Instant.now()).build();
        when(getTicketUseCase.getTicketVisibleTo(eq(ticketId), eq("buyer@example.com"), eq(false))).thenReturn(t);
        when(ticketAvailabilityUseCase.availabilityOf(org.mockito.ArgumentMatchers.any(Ticket.class))).thenReturn(
                new com.ticketing.catalog.application.port.TicketAvailability(true, true, true, true, null, null, 2, false, false));
        var r = mvc.perform(get("/api/ticket/{id}", ticketId).with(jwt().jwt(j -> j.subject("buyer@example.com")))).andExpect(status().isOk());
        for (String legacy : new String[]{"ticketId", "ticketTypeId", "eventId", "ownerEmail", "holderName", "holderEmail", "status", "validFrom",
                "validUntil", "qrPayload", "source", "maxEntries", "transferCount", "priceCents"}) {
            r.andExpect(jsonPath("$." + legacy).exists());
        }
        r.andExpect(jsonPath("$.qrPayload").value("QR")).andExpect(jsonPath("$.canTransfer").value(true)).andExpect(jsonPath("$.remainingTransfers").value(2));
    }

    @Test
    void aVoidReasonOverFiveHundredCharactersIsRejectedAndNothingIsVoided() throws Exception {
        String body = "{\"status\":\"VOID\",\"reason\":\"" + "x".repeat(501) + "\"}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/ticket/{id}/status", ticketId)
                        .with(jwt().jwt(j -> j.subject("admin@example.com").claim("roles", List.of("ADMIN"))).authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        verify(voidTicketUseCase, never()).voidTicket(any());
    }

    @Test
    void anotherOrganizersTicketCannotBeVoidedAndLooksMissing() throws Exception {
        UUID eventId = UUID.randomUUID();
        when(ticketRepositoryPort.findEventIdByTicketId(ticketId)).thenReturn(java.util.Optional.of(eventId));
        when(eventAccessPort.canManage(eq(eventId), any())).thenReturn(false);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/ticket/{id}/status", ticketId)
                        .with(jwt().jwt(j -> j.subject("other@example.com").claim("roles", List.of("ORGANIZER"))).authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER")))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"VOID\",\"reason\":\"r\"}"))
                .andExpect(status().isNotFound());
        verify(voidTicketUseCase, never()).voidTicket(any());
    }

    /** TC-TKT-04-04: the resend route has no destination parameter; a body carrying one is ignored and the use case sees only (ticket, caller, admin). */
    @Test
    void aClientSuppliedResendDestinationIsIgnored() throws Exception {
        mvc.perform(post("/api/ticket/{id}/resend", ticketId)
                        .with(jwt().jwt(j -> j.subject("admin@example.com").claim("roles", List.of("ADMIN"))).authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"toEmail\":\"attacker@example.com\",\"holderEmail\":\"attacker@example.com\"}"))
                .andExpect(status().isAccepted());
        verify(resendTicketUseCase, org.mockito.Mockito.times(1)).resendTicket(eq(ticketId), eq("admin@example.com"), eq(true));
    }

    /** TC-TKT-03-01: holder is not owner. Visibility is decided by the owner and the use case result; a holder gets what the use case gives (404). */
    @Test
    void aHolderWhoIsNotTheOwnerGetsTheSame404AsAMissingTicketWhileTheOwnerSeesItWithItsQr() throws Exception {
        Ticket t = Ticket.builder().ticketId(ticketId).ticketTypeId(UUID.randomUUID()).eventId(UUID.randomUUID()).ownerEmail("a@example.com")
                .holderName("B").holderEmail("b@example.com").status(TicketStatus.ISSUED).qrPayload("QR-A").maxEntries(1)
                .validFrom(Instant.now()).validUntil(Instant.now()).build();
        when(getTicketUseCase.getTicketVisibleTo(eq(ticketId), eq("a@example.com"), eq(false))).thenReturn(t);
        when(getTicketUseCase.getTicketVisibleTo(eq(ticketId), eq("b@example.com"), eq(false))).thenThrow(new TicketNotFoundException(ticketId));
        when(ticketAvailabilityUseCase.availabilityOf(org.mockito.ArgumentMatchers.any(Ticket.class))).thenReturn(
                new com.ticketing.catalog.application.port.TicketAvailability(true, true, true, false, null, null, 2, false, false));

        mvc.perform(get("/api/ticket/{id}", ticketId).with(jwt().jwt(j -> j.subject("a@example.com")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.qrPayload").value("QR-A")).andExpect(jsonPath("$.holderEmail").value("b@example.com"));
        mvc.perform(get("/api/ticket/{id}", ticketId).with(jwt().jwt(j -> j.subject("b@example.com")))).andExpect(status().isNotFound());
    }

    /** TC-TKT-03-S2: an ADMIN reads state and holder data (support need) but never somebody else's QR; a plain buyer cannot read it at all. */
    @Test
    void anAdminReadingSomeoneElsesTicketSeesItsStateAndNeverItsQr() throws Exception {
        Ticket t = Ticket.builder().ticketId(ticketId).ticketTypeId(UUID.randomUUID()).eventId(UUID.randomUUID()).ownerEmail("a@example.com")
                .holderName("B").holderEmail("b@example.com").status(TicketStatus.ISSUED).qrPayload("QR-A").maxEntries(1)
                .validFrom(Instant.now()).validUntil(Instant.now()).build();
        when(getTicketUseCase.getTicketVisibleTo(eq(ticketId), eq("admin@example.com"), eq(true))).thenReturn(t);
        when(ticketAvailabilityUseCase.availabilityOf(org.mockito.ArgumentMatchers.any(Ticket.class))).thenReturn(
                new com.ticketing.catalog.application.port.TicketAvailability(true, true, true, true, null, null, 2, false, false));
        mvc.perform(get("/api/ticket/{id}", ticketId)
                        .with(jwt().jwt(j -> j.subject("admin@example.com").claim("roles", List.of("ADMIN"))).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ISSUED")).andExpect(jsonPath("$.ownerEmail").value("a@example.com"))
                .andExpect(jsonPath("$.qrPayload").doesNotExist());
    }
}
