package com.ticketing.payment.infrastructure.catalog;

import com.ticketing.shared.application.port.RefundClaimGuardPort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class RefundClaimGuardAdapter implements RefundClaimGuardPort {

    private final JdbcTemplate jdbc;

    @Override
    public boolean hasActiveRefundClaim(UUID reservationId) {
        Boolean active = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM payment_requests WHERE reservation_id = ? "
                + "AND refund_state IN ('CLAIMED', 'SUBMITTING', 'UNCONFIRMED'))", Boolean.class, reservationId);
        return Boolean.TRUE.equals(active);
    }
}
