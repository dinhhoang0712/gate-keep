package com.ticketing.catalog.web.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;

/** Numeric fields are strict: a fractional or quoted number is a 400, never silently rounded or coerced. */
public record CreateTicketTypeRequest(
        @NotBlank String name,
        /** Required; 0 is a valid (free) price. Never defaulted. */
        @JsonDeserialize(using = StrictWholeNumber.LongValue.class) @NotNull @PositiveOrZero Long priceCents,
        @JsonDeserialize(using = StrictWholeNumber.IntValue.class) @Min(1) int quota,
        @NotNull Instant validFrom,
        @NotNull Instant validUntil,
        /** Scans allowed per ticket (a 2-day pass = 2); omitted = 1. */
        @JsonDeserialize(using = StrictWholeNumber.IntValue.class) @Min(1) @Max(50) Integer maxEntries,
        /** Tickets sold together per unit (a pack of 4 at one price = 4); omitted = 1. */
        @JsonDeserialize(using = StrictWholeNumber.IntValue.class) @Min(1) @Max(20) Integer bundleSize
) {
}
