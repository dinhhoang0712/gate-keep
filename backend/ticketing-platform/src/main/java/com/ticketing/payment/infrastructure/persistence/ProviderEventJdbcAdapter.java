package com.ticketing.payment.infrastructure.persistence;

import com.ticketing.payment.application.port.ProviderEventPort;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class ProviderEventJdbcAdapter implements ProviderEventPort {

    private final JdbcTemplate jdbc;

    @Override
    public boolean record(ProviderEvent e) {
        String material = String.join("|", e.direction(), nz(e.classification()), nz(e.responseCode()), nz(e.transactionStatus()),
                nz(e.providerTxnNo()), nz(e.transactionType()), String.valueOf(e.amountCents()), nz(e.fingerprintSeed()));
        return jdbc.update("""
                INSERT INTO payment_provider_events(payment_request_id, direction, classification, provider_response_code,
                    provider_transaction_status, provider_txn_no, provider_transaction_type, amount_cents, tmn_code_match,
                    signature_verified, fingerprint)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT (payment_request_id, direction, fingerprint) DO NOTHING
                """, e.paymentRequestId(), e.direction(), e.classification(), trunc(e.responseCode(), 8), trunc(e.transactionStatus(), 8),
                trunc(e.providerTxnNo(), 64), trunc(e.transactionType(), 4), e.amountCents(), e.tmnCodeMatch(),
                e.signatureVerified(), sha256(material)) == 1;
    }

    @Override
    public List<Stored> forPayment(UUID paymentRequestId) {
        return jdbc.query("""
                SELECT event_id, payment_request_id, direction, classification, provider_response_code, provider_transaction_status,
                       provider_txn_no, provider_transaction_type, amount_cents, tmn_code_match, signature_verified, occurred_at
                FROM payment_provider_events WHERE payment_request_id = ? ORDER BY occurred_at, event_id
                """, (rs, i) -> new Stored(rs.getLong(1), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getString(7), rs.getString(8), (Long) rs.getObject(9), rs.getBoolean(10), rs.getBoolean(11),
                rs.getTimestamp(12).toInstant()), paymentRequestId);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String trunc(String s, int max) {
        return s == null ? null : s.length() <= max ? s : s.substring(0, max);
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
