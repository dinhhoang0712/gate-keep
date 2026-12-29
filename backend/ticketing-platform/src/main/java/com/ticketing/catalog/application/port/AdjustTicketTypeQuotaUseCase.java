package com.ticketing.catalog.application.port;

import com.ticketing.catalog.domain.model.TicketType;

public interface AdjustTicketTypeQuotaUseCase {
    TicketType adjustQuota(AdjustTicketTypeQuotaCommand command);
}
