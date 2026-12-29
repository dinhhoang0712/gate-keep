package com.ticketing.catalog.web.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** Strict whole numbers (a fractional or quoted number is a 400). {@code expectedQuota} is the quota the screen showed. */
public record AdjustTicketTypeQuotaRequest(
        @JsonDeserialize(using = StrictWholeNumber.IntValue.class) @Min(1) int quota,
        @JsonDeserialize(using = StrictWholeNumber.IntValue.class) @Min(1) int expectedQuota,
        @Size(max = 250) String reason
) {
}
