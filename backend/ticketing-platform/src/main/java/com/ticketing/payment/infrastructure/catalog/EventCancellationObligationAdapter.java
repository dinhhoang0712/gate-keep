package com.ticketing.payment.infrastructure.catalog;

import com.ticketing.payment.application.port.FinancialCasePort;
import com.ticketing.shared.application.port.EventCancellationObligationPort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** D-10: a COMPLETED MOCK/VNPAY payment with ISSUED tickets of a cancelled event owes the buyer a refund. FREE payments are excluded. */
@Component
@RequiredArgsConstructor
public class EventCancellationObligationAdapter implements EventCancellationObligationPort {

    private final JdbcTemplate jdbc;
    private final FinancialCasePort cases;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int openObligationsForCancelledEvent(UUID eventId) {
        List<Row> rows = jdbc.query("SELECT p.payment_request_id, p.reservation_id, p.provider_environment FROM payment_requests p "
                + "WHERE p.status = 'COMPLETED' AND p.provider IN ('MOCK', 'VNPAY') AND EXISTS (SELECT 1 FROM tickets t "
                + "WHERE t.reservation_id = p.reservation_id AND t.event_id = ? AND t.status = 'ISSUED')",
                (rs, n) -> new Row(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3)), eventId);
        int opened = 0;
        for (Row r : rows) {
            if (cases.open(new FinancialCasePort.CaseDraft(r.paymentId(), r.reservationId(),
                    FinancialCasePort.CAPTURE_ON_CANCELLED_EVENT_ISSUED, eventId.toString(), "HIGH", r.environment(),
                    "The event was cancelled while a captured payment still has issued tickets; a refund is owed to the buyer"))) {
                opened++;
            }
        }
        return opened;
    }

    private record Row(UUID paymentId, UUID reservationId, String environment) {
    }
}
