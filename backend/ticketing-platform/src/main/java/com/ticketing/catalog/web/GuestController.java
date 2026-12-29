package com.ticketing.catalog.web;

import com.ticketing.catalog.application.port.InviteGuestsUseCase;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.Guest;
import com.ticketing.catalog.application.port.InviteGuestsUseCase.InviteGuestsCommand;
import com.ticketing.catalog.web.dto.TicketResponse;
import com.ticketing.shared.web.AuthenticatedUser;
import com.ticketing.shared.web.AuditRefusals;
import com.ticketing.shared.web.ManagementAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class GuestController {

    private final InviteGuestsUseCase inviteGuestsUseCase;
    private final ManagementAccess access;
    private final AuditRefusals refusals;

    public record GuestRequest(@NotBlank @Size(max = 255) String name, @NotBlank @Email @Size(max = 255) String email) {
    }

    public record InviteGuestsRequest(@NotNull UUID ticketTypeId, @NotEmpty @Size(max = 200) List<@Valid GuestRequest> guests) {
    }

    /** ADMIN or the event's ORGANIZER: complimentary tickets for a guest list. */
    @PostMapping("/api/manage/events/{eventId}/guests")
    public ResponseEntity<List<TicketResponse>> inviteGuests(@PathVariable UUID eventId, @Valid @RequestBody InviteGuestsRequest request,
                                                             @AuthenticationPrincipal Jwt jwt, Authentication authentication,
                                                             @org.springframework.web.bind.annotation.RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.matches("[A-Za-z0-9_.:-]{1,64}")) {
            throw new com.ticketing.catalog.domain.exception.InvalidEventInputException("Idempotency-Key must be 1 to 64 characters of A-Z a-z 0-9 _ . : -");
        }
        var tickets = refusals.around("GUESTS_INVITED", "EVENT", eventId, eventId, () -> {
            access.assertCanManage(eventId, jwt, authentication);
            return inviteGuestsUseCase.inviteGuests(new InviteGuestsCommand(eventId, request.ticketTypeId(),
                    request.guests().stream().map(g -> new Guest(g.name(), g.email())).toList(), AuthenticatedUser.email(jwt), idempotencyKey));
        });
        return ResponseEntity.status(HttpStatus.CREATED).body(tickets.stream().map(t -> TicketResponse.from(t).withoutQr()).toList());
    }
}
