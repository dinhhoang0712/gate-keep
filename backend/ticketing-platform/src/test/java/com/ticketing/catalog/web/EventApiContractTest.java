package com.ticketing.catalog.web;

import com.ticketing.catalog.application.port.CreateEventUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.AdjustTicketTypeQuotaUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.EventRepositoryPort;
import com.ticketing.catalog.application.port.GetEventUseCase;
import com.ticketing.catalog.application.port.ListEventsUseCase;
import com.ticketing.catalog.application.port.ListTicketTypesForEventUseCase;
import com.ticketing.catalog.application.port.UpdateEventCommand;
import com.ticketing.catalog.application.port.UpdateEventUseCase;
import com.ticketing.catalog.domain.exception.InvalidEventChangeException;
import com.ticketing.catalog.domain.exception.InvalidEventInputException;
import com.ticketing.catalog.domain.model.Event;
import com.ticketing.catalog.domain.model.EventCategory;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.domain.model.TicketType;
import com.ticketing.shared.application.port.EventAccessPort;
import com.ticketing.shared.config.CorsConfig;
import com.ticketing.shared.config.SecurityConfig;
import com.ticketing.shared.web.ManagementAccess;
import com.ticketing.shared.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BATCH-03 HTTP contract over the real controllers, security chain and GlobalExceptionHandler: invalid input is 400,
 * a rule of the current state is 409; paging/filter parameters; the public response shape. Use cases are mocked, so this
 * checks the web contract (the services' own rules are covered by the unit and PostgreSQL suites).
 */
@WebMvcTest(controllers = {EventController.class, TicketTypeController.class})
@Import({com.ticketing.support.AuditWebTestConfig.class, com.ticketing.shared.config.ClockConfig.class, SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class, ManagementAccess.class,
        com.ticketing.shared.web.ratelimit.InMemoryRateLimiter.class,
        com.ticketing.shared.security.CurrentAuthorityTestConfiguration.class})
class EventApiContractTest {

    @Autowired MockMvc mvc;
    @MockBean CreateEventUseCase createEvent;
    @MockBean GetEventUseCase getEvent;
    @MockBean ListEventsUseCase listEvents;
    @MockBean UpdateEventUseCase updateEvent;
    @MockBean CreateTicketTypeUseCase createTicketType;
    @MockBean AdjustTicketTypeQuotaUseCase adjustTicketTypeQuota;
    @MockBean ListTicketTypesForEventUseCase listTicketTypes;
    @MockBean EventAccessPort eventAccess;

    private final UUID eventId = UUID.randomUUID();

    private static RequestPostProcessor organizer() {
        return jwt().jwt(j -> j.subject("org@x.com").claim("roles", List.of("ORGANIZER")))
                .authorities(new SimpleGrantedAuthority("ROLE_ORGANIZER"));
    }

    private static final String TYPE_OK = """
            {"name":"GA","priceCents":%s,"quota":%s,"validFrom":"2099-01-01T09:00:00Z","validUntil":"2099-01-01T13:00:00Z"}""";

    private org.springframework.test.web.servlet.ResultActions postType(String body) throws Exception {
        when(eventAccess.canManage(eq(eventId), any())).thenReturn(true);
        return mvc.perform(post("/api/event/{id}/ticket-types", eventId).with(organizer())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private org.springframework.test.web.servlet.ResultActions postEvent(String body) throws Exception {
        return mvc.perform(post("/api/event").with(organizer()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private org.springframework.test.web.servlet.ResultActions patchEvent(String body) throws Exception {
        when(eventAccess.canManage(eq(eventId), any())).thenReturn(true);
        return mvc.perform(patch("/api/event/{id}", eventId).with(organizer()).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    // ---------------------------------------------------------------- create event: 400

    @Test
    void malformedOrUnreadableEventBodiesAre400AndNeverReachTheService() throws Exception {
        String future = "\"startsAt\":\"2099-01-01T10:00:00Z\",\"endsAt\":\"2099-01-01T12:00:00Z\"";
        postEvent("{not json").andExpect(status().isBadRequest());
        postEvent("{\"name\":\"G\"," + future + ",\"category\":\"JAZZ\"}").andExpect(status().isBadRequest());
        postEvent("{\"name\":\"G\"," + future + ",\"status\":\"ARCHIVED\"}").andExpect(status().isBadRequest());
        postEvent("{\"name\":\"G\",\"startsAt\":\"yesterday\",\"endsAt\":\"2099-01-01T12:00:00Z\"}").andExpect(status().isBadRequest());
        postEvent("{\"name\":\"  \"," + future + "}").andExpect(status().isBadRequest());
        postEvent("{" + future + "}").andExpect(status().isBadRequest());
        postEvent("{\"name\":\"G\",\"startsAt\":\"2001-01-01T10:00:00Z\",\"endsAt\":\"2099-01-01T12:00:00Z\"}").andExpect(status().isBadRequest());
        verifyNoInteractions(createEvent);
    }

    @Test
    void aServiceInputRejectionIs400WithTheErrorContractAndALifecycleConflictIs409() throws Exception {
        doThrow(new InvalidEventInputException("endsAt must be after startsAt")).when(createEvent).createEvent(any());
        postEvent("{\"name\":\"G\",\"startsAt\":\"2099-01-01T12:00:00Z\",\"endsAt\":\"2099-01-01T10:00:00Z\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").exists());

        doThrow(new InvalidEventInputException("A cancellation reason is required")).when(updateEvent).updateEvent(any());
        patchEvent("{\"status\":\"CANCELLED\"}").andExpect(status().isBadRequest());

        doThrow(new InvalidEventChangeException("The event has already ended")).when(updateEvent).updateEvent(any());
        patchEvent("{\"name\":\"X\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void patchRejectsBadEnumsAndDatesAndPassesTheReasonAndActorToTheService() throws Exception {
        patchEvent("{\"status\":\"PAUSED\"}").andExpect(status().isBadRequest());
        patchEvent("{\"category\":\"jazz\"}").andExpect(status().isBadRequest());
        patchEvent("{\"startsAt\":\"2099-13-45\"}").andExpect(status().isBadRequest());
        patchEvent("{\"clearSalesSchedule\":\"maybe\"}").andExpect(status().isBadRequest());
        verify(updateEvent, never()).updateEvent(any());

        when(updateEvent.updateEvent(any())).thenReturn(Event.builder().eventId(eventId).name("E").status(EventStatus.CANCELLED)
                .startsAt(Instant.parse("2099-01-01T10:00:00Z")).endsAt(Instant.parse("2099-01-01T12:00:00Z"))
                .category(EventCategory.MUSIC).organizerId("org@x.com").cancelledBy("admin@x.com")
                .cancelledAt(Instant.parse("2098-12-31T00:00:00Z")).cancelReason("Artist withdrew").build());
        patchEvent("{\"status\":\"CANCELLED\",\"cancelReason\":\"Artist withdrew\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelReason").value("Artist withdrew"))
                .andExpect(jsonPath("$.cancelledAt").exists())
                .andExpect(jsonPath("$.cancelledBy").doesNotExist())
                .andExpect(jsonPath("$.organizerId").doesNotExist());
        ArgumentCaptor<UpdateEventCommand> cmd = ArgumentCaptor.forClass(UpdateEventCommand.class);
        verify(updateEvent).updateEvent(cmd.capture());
        assertThat(cmd.getValue().cancelReason()).isEqualTo("Artist withdrew");
        assertThat(cmd.getValue().actorEmail()).isEqualTo("org@x.com");
    }

    // ---------------------------------------------------------------- ticket types

    @Test
    void ticketTypeBodiesWithMissingNegativeOrMalformedValuesAre400() throws Exception {
        postType("{\"name\":\"GA\",\"quota\":5,\"validFrom\":\"2099-01-01T09:00:00Z\",\"validUntil\":\"2099-01-01T13:00:00Z\"}")
                .andExpect(status().isBadRequest()); // price missing: never defaulted to 0
        postType(TYPE_OK.formatted("-1", "5")).andExpect(status().isBadRequest());
        postType(TYPE_OK.formatted("1000", "0")).andExpect(status().isBadRequest());
        postType(TYPE_OK.formatted("\"abc\"", "5")).andExpect(status().isBadRequest());
        postType(TYPE_OK.formatted("10.5", "5")).andExpect(status().isBadRequest()); // no silent rounding
        postType(TYPE_OK.formatted("1000", "2.9")).andExpect(status().isBadRequest());
        postType(TYPE_OK.formatted("\"1000\"", "5")).andExpect(status().isBadRequest()); // quoted number is not coerced
        postType(TYPE_OK.formatted("1000", "5").replace("\"quota\":5", "\"quota\":5,\"maxEntries\":51")).andExpect(status().isBadRequest());
        postType(TYPE_OK.formatted("1000", "5").replace("\"quota\":5", "\"quota\":5,\"bundleSize\":21")).andExpect(status().isBadRequest());
        postType(TYPE_OK.formatted("1000", "5").replace("\"name\":\"GA\"", "\"name\":\" \"")).andExpect(status().isBadRequest());
        verifyNoInteractions(createTicketType);
    }

    @Test
    void zeroPriceIsValidAndServiceOutcomesMapTo400And409() throws Exception {
        when(createTicketType.createTicketType(any())).thenReturn(TicketType.builder().ticketTypeId(UUID.randomUUID()).eventId(eventId)
                .name("GA").priceCents(0).quota(5).validFrom(Instant.parse("2099-01-01T09:00:00Z"))
                .validUntil(Instant.parse("2099-01-01T13:00:00Z")).maxEntries(1).bundleSize(1).build());
        postType(TYPE_OK.formatted("0", "5")).andExpect(status().isCreated());
        ArgumentCaptor<CreateTicketTypeCommand> cmd = ArgumentCaptor.forClass(CreateTicketTypeCommand.class);
        verify(createTicketType).createTicketType(cmd.capture());
        assertThat(cmd.getValue().priceCents()).isZero();
        assertThat(cmd.getValue().maxEntries()).isEqualTo(1);
        assertThat(cmd.getValue().bundleSize()).isEqualTo(1);

        doThrow(new InvalidEventInputException("priceCents is out of the supported range")).when(createTicketType).createTicketType(any());
        postType(TYPE_OK.formatted("9007199254740991", "5")).andExpect(status().isBadRequest());
        doThrow(new InvalidEventChangeException("Ticket types cannot be added to a CANCELLED event")).when(createTicketType).createTicketType(any());
        postType(TYPE_OK.formatted("1000", "5")).andExpect(status().isConflict());
    }

    // ---------------------------------------------------------------- adjust quota

    private org.springframework.test.web.servlet.ResultActions patchQuota(String body) throws Exception {
        when(eventAccess.canManage(eq(eventId), any())).thenReturn(true);
        return mvc.perform(patch("/api/event/{id}/ticket-types/{t}/quota", eventId, UUID.randomUUID()).with(organizer())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void quotaAdjustmentRejectsMalformedNumbersAndNeverReachesTheService() throws Exception {
        patchQuota("{\"quota\":0,\"expectedQuota\":5}").andExpect(status().isBadRequest());
        patchQuota("{\"quota\":7.5,\"expectedQuota\":5}").andExpect(status().isBadRequest());
        patchQuota("{\"quota\":\"7\",\"expectedQuota\":5}").andExpect(status().isBadRequest());
        patchQuota("{\"quota\":7}").andExpect(status().isBadRequest());
        verifyNoInteractions(adjustTicketTypeQuota);
    }

    @Test
    void quotaAdjustmentReturnsTheTicketTypeAndMapsConflictsTo409WithACode() throws Exception {
        when(adjustTicketTypeQuota.adjustQuota(any())).thenReturn(TicketType.builder().ticketTypeId(UUID.randomUUID()).eventId(eventId)
                .name("GA").priceCents(0).quota(9).validFrom(Instant.parse("2099-01-01T09:00:00Z"))
                .validUntil(Instant.parse("2099-01-01T13:00:00Z")).maxEntries(1).bundleSize(1).build());
        patchQuota("{\"quota\":9,\"expectedQuota\":5,\"reason\":\"them cho\"}").andExpect(status().isOk()).andExpect(jsonPath("$.quota").value(9));

        doThrow(new com.ticketing.catalog.domain.exception.TicketTypeQuotaConflictException(
                com.ticketing.catalog.domain.exception.TicketTypeQuotaConflictException.QUOTA_BELOW_COMMITTED, "below"))
                .when(adjustTicketTypeQuota).adjustQuota(any());
        patchQuota("{\"quota\":1,\"expectedQuota\":5}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_BELOW_COMMITTED"));
    }

    // ---------------------------------------------------------------- catalog list parameters

    @Test
    void publicListKeepsTheLegacyArrayWithoutPagingParameters() throws Exception {
        when(listEvents.listPublicEvents(any(), any())).thenReturn(List.of());
        mvc.perform(get("/api/event")).andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
        verify(listEvents).listPublicEvents(null, null);
        verify(listEvents, never()).listPublicEventsPage(any(), any(), anyInt(), anyInt());
    }

    @Test
    void publicListPagesWithDefaultsAndClampsTheSizeToOneHundred() throws Exception {
        when(listEvents.listPublicEventsPage(any(), any(), anyInt(), anyInt()))
                .thenReturn(new EventRepositoryPort.EventPage(List.of(), 0));
        mvc.perform(get("/api/event").param("page", "0")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray()).andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20)).andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.first").value(true)).andExpect(jsonPath("$.last").value(true));
        verify(listEvents).listPublicEventsPage(null, null, 0, 20);

        mvc.perform(get("/api/event").param("size", "500").param("category", "MUSIC").param("q", "rock")).andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100));
        verify(listEvents).listPublicEventsPage("rock", EventCategory.MUSIC, 0, 100);
    }

    @Test
    void publicListCarriesMinPriceCentsFromOneGroupedLookupForTheWholePage() throws Exception {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        var starts = Instant.parse("2099-01-01T10:00:00Z");
        List<Event> events = List.of(a, b, c).stream().map(id -> Event.builder().eventId(id).name("E").status(EventStatus.PUBLISHED)
                .startsAt(starts).endsAt(starts.plusSeconds(3600)).category(EventCategory.MUSIC).organizerId("o@x.com").build()).toList();
        when(listEvents.listPublicEventsPage(any(), any(), anyInt(), anyInt())).thenReturn(new EventRepositoryPort.EventPage(events, 3));
        when(listEvents.minPriceCents(any())).thenReturn(java.util.Map.of(a, 0L, b, 150_000L)); // c has no available ticket type
        mvc.perform(get("/api/event").param("page", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].minPriceCents").value(0))
                .andExpect(jsonPath("$.content[1].minPriceCents").value(150000))
                .andExpect(jsonPath("$.content[2].minPriceCents").doesNotExist());
        // N events, ONE lookup: no per-event query (no N+1)
        verify(listEvents, org.mockito.Mockito.times(1)).minPriceCents(any());

        when(listEvents.listPublicEvents(any(), any())).thenReturn(events);
        mvc.perform(get("/api/event")).andExpect(status().isOk()).andExpect(jsonPath("$[1].minPriceCents").value(150000));
        verify(listEvents, org.mockito.Mockito.times(2)).minPriceCents(any());
    }

    @Test
    void singleEventResponseCarriesMinPriceCents() throws Exception {
        var starts = Instant.now().plusSeconds(86_400);
        when(getEvent.getEvent(eventId)).thenReturn(Event.builder().eventId(eventId).name("E").status(EventStatus.PUBLISHED)
                .startsAt(starts).endsAt(starts.plusSeconds(3600)).category(EventCategory.MUSIC).organizerId("o@x.com").build());
        when(listEvents.minPriceCents(any())).thenReturn(java.util.Map.of(eventId, 99_000L));
        mvc.perform(get("/api/event/{id}", eventId)).andExpect(status().isOk()).andExpect(jsonPath("$.minPriceCents").value(99000));
    }

    @Test
    void invalidPagingOrFilterParametersAre400() throws Exception {
        mvc.perform(get("/api/event").param("page", "-1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/event").param("size", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/event").param("size", "-5")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/event").param("page", "abc")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/event").param("size", "2.5")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/event").param("category", "jazz")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/event").param("category", "music")).andExpect(status().isBadRequest()); // case-sensitive, no guessing
        mvc.perform(get("/api/manage/events").with(organizer()).param("status", "BOGUS")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/manage/events").with(organizer()).param("page", "-1")).andExpect(status().isBadRequest());
        verifyNoInteractions(listEvents);
    }

    @Test
    void managementListSendsFiltersToTheServiceAndReturnsAPage() throws Exception {
        when(listEvents.listManageableEventsPage(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new EventRepositoryPort.EventPage(List.of(), 41));
        mvc.perform(get("/api/manage/events").with(organizer()).param("status", "DRAFT").param("category", "ARTS")
                        .param("q", "x").param("page", "1").param("size", "20"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(41))
                .andExpect(jsonPath("$.totalPages").value(3)).andExpect(jsonPath("$.first").value(false)).andExpect(jsonPath("$.last").value(false));
        verify(listEvents).listManageableEventsPage(any(), eq("x"), eq(EventStatus.DRAFT), eq(EventCategory.ARTS),
                eq(EventRepositoryPort.ManageSort.NEWEST), eq(1), eq(20));
    }

    @Test
    void managementListDefaultsToNewestAndAcceptsAWhitelistedSort() throws Exception {
        when(listEvents.listManageableEventsPage(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new EventRepositoryPort.EventPage(List.of(), 0));
        mvc.perform(get("/api/manage/events").with(organizer()).param("page", "0")).andExpect(status().isOk());
        verify(listEvents).listManageableEventsPage(any(), any(), any(), any(), eq(EventRepositoryPort.ManageSort.NEWEST), eq(0), anyInt());
        mvc.perform(get("/api/manage/events").with(organizer()).param("sort", "start")).andExpect(status().isOk());
        verify(listEvents).listManageableEventsPage(any(), any(), any(), any(), eq(EventRepositoryPort.ManageSort.START_DESC), eq(0), anyInt());
        mvc.perform(get("/api/manage/events").with(organizer()).param("sort", "START_ASC")).andExpect(status().isOk());
        verify(listEvents).listManageableEventsPage(any(), any(), any(), any(), eq(EventRepositoryPort.ManageSort.START_ASC), eq(0), anyInt());
    }

    @Test
    void anUnknownManagementSortIs400() throws Exception {
        mvc.perform(get("/api/manage/events").with(organizer()).param("sort", "price")).andExpect(status().isBadRequest());
        verifyNoInteractions(listEvents);
    }
}
