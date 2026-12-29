package com.gatekeep.catalog.application.port;

import com.gatekeep.catalog.domain.model.TicketType;

public interface AdjustTicketTypeQuotaUseCase {
    TicketType adjustQuota(AdjustTicketTypeQuotaCommand command);
}
