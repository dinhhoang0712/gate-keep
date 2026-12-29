package com.ticketing.checkin.web.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.UUID;

public record RegisterDeviceRequest(@NotBlank @jakarta.validation.constraints.Size(max = 255) String label, UUID eventId) {
}
