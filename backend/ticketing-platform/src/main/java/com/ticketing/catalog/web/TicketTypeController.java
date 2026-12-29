package com.ticketing.catalog.web;

import com.ticketing.catalog.application.port.AdjustTicketTypeQuotaCommand;
import com.ticketing.catalog.application.port.AdjustTicketTypeQuotaUseCase;
import com.ticketing.catalog.application.port.CreateTicketTypeCommand;
import com.ticketing.catalog.application.port.CreateTicketTypeUseCase;
import com.ticketing.catalog.application.port.ListTicketTypesForEventUseCase;
import com.ticketing.catalog.web.dto.AdjustTicketTypeQuotaRequest;
import com.ticketing.catalog.web.dto.CreateTicketTypeRequest;
import com.ticketing.catalog.application.port.GetEventUseCase;
import com.ticketing.catalog.domain.exception.EventNotFoundException;
import com.ticketing.catalog.domain.model.EventStatus;
import com.ticketing.catalog.web.dto.TicketTypeResponse;
import com.ticketing.shared.web.AuditRefusals;
import com.ticketing.shared.web.ManagementAccess;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/event/{eventId}/ticket-types")
@RequiredArgsConstructor
public class TicketTypeController {

    private final CreateTicketTypeUseCase createTicketTypeUseCase;
    private final AdjustTicketTypeQuotaUseCase adjustTicketTypeQuotaUseCase;
    private final ListTicketTypesForEventUseCase listTicketTypesForEventUseCase;
    private final GetEventUseCase getEventUseCase;
    private final ManagementAccess access;
    private final AuditRefusals refusals;

    @PostMapping
    public ResponseEntity<TicketTypeResponse> createTicketType(@PathVariable UUID eventId,
                                                                @Valid @RequestBody CreateTicketTypeRequest request,
                                                                @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        var ticketType = refusals.around("TICKET_TYPE_CREATED", "EVENT", eventId, eventId, () -> {
            access.assertCanManage(eventId, jwt, authentication);
            return createTicketTypeUseCase.createTicketType(new CreateTicketTypeCommand(
                    eventId, request.name(), request.priceCents(), request.quota(), request.validFrom(), request.validUntil(),
                    request.maxEntries() == null ? 1 : request.maxEntries(),
                    request.bundleSize() == null ? 1 : request.bundleSize()));
        });
        return ResponseEntity.status(HttpStatus.CREATED).body(TicketTypeResponse.from(ticketType));
    }

    /** Sets the quota ("add slots" is current + n). Owner of the event or ADMIN; 409 when stale or below what is sold or held. */
    @PatchMapping("/{ticketTypeId}/quota")
    public TicketTypeResponse adjustQuota(@PathVariable UUID eventId, @PathVariable UUID ticketTypeId,
                                          @Valid @RequestBody AdjustTicketTypeQuotaRequest request,
                                          @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
        var ticketType = refusals.around("TICKET_TYPE_QUOTA_CHANGED", "TICKET_TYPE", ticketTypeId, eventId, () -> {
            access.assertCanManage(eventId, jwt, authentication);
            return adjustTicketTypeQuotaUseCase.adjustQuota(new AdjustTicketTypeQuotaCommand(
                    eventId, ticketTypeId, request.quota(), request.expectedQuota(), request.reason()));
        });
        return TicketTypeResponse.from(ticketType);
    }

    @GetMapping
    public List<TicketTypeResponse> listTicketTypes(@PathVariable UUID eventId, @AuthenticationPrincipal Jwt jwt,
                                                    Authentication authentication) {
        if (getEventUseCase.getEvent(eventId).getStatus() != EventStatus.PUBLISHED
                && !access.canManageWithCurrentAuthority(eventId, jwt)) {
            throw new EventNotFoundException(eventId);
        }
        return listTicketTypesForEventUseCase.listTicketTypesForEvent(eventId).stream()
                .map(TicketTypeResponse::from)
                .toList();
    }
}
