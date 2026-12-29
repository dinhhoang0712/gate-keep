package com.ticketing.payment.infrastructure.persistence;

import com.ticketing.payment.application.port.AdminPaymentQueryPort;
import com.ticketing.payment.domain.model.PaymentRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class AdminPaymentQueryJdbcAdapter implements AdminPaymentQueryPort {

    private final JdbcTemplate jdbc;
    private final SpringDataPaymentRequestJpaRepository jpa;

    private static String where(Filter f, List<Object> args) {
        StringBuilder w = new StringBuilder(" WHERE 1=1");
        add(w, args, "status", f.status());
        add(w, args, "provider", f.provider());
        add(w, args, "provider_environment", f.environment());
        add(w, args, "reconciliation_state", f.reconciliationState());
        add(w, args, "refund_state", f.refundState());
        if (f.query() != null && !f.query().isBlank()) {
            String q = f.query().trim();
            try {
                UUID id = UUID.fromString(q);
                w.append(" AND (payment_request_id = ? OR reservation_id = ?)");
                args.add(id);
                args.add(id);
            } catch (IllegalArgumentException notUuid) {
                w.append(" AND (txn_ref = ? OR provider_txn_no = ?)");
                args.add(q);
                args.add(q);
            }
        }
        return w.toString();
    }

    private static void add(StringBuilder w, List<Object> args, String column, String value) {
        if (value != null && !value.isBlank()) {
            w.append(" AND ").append(column).append(" = ?");
            args.add(value.trim());
        }
    }

    @Override
    public List<PaymentRequest> search(Filter filter, int page, int size) {
        List<Object> args = new ArrayList<>();
        String w = where(filter, args);
        List<Long> ids = jdbc.queryForList("SELECT id FROM payment_requests" + w + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                Long.class, appendPaging(args, page, size));
        var byId = new java.util.HashMap<Long, PaymentRequest>();
        jpa.findAllById(ids).forEach(e -> byId.put(e.getId(), PaymentRequestRepositoryAdapter.toDomainPublic(e)));
        return ids.stream().map(byId::get).filter(java.util.Objects::nonNull).toList();
    }

    private static Object[] appendPaging(List<Object> args, int page, int size) {
        List<Object> all = new ArrayList<>(args);
        all.add(size);
        all.add((long) page * size);
        return all.toArray();
    }

    @Override
    public long count(Filter filter) {
        List<Object> args = new ArrayList<>();
        String w = where(filter, args);
        Long n = jdbc.queryForObject("SELECT count(*) FROM payment_requests" + w, Long.class, args.toArray());
        return n == null ? 0 : n;
    }
}
