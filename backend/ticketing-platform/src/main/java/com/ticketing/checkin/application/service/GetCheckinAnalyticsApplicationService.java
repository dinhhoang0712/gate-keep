package com.ticketing.checkin.application.service;

import com.ticketing.checkin.application.port.CheckinAnalytics;
import com.ticketing.checkin.application.port.CheckinAnalytics.DeviceLine;
import com.ticketing.checkin.application.port.CheckinAnalytics.OfflineSync;
import com.ticketing.checkin.application.port.GetCheckinAnalyticsUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Check-in Operations analytics. One snapshot transaction (REPEATABLE READ is not needed: every figure is a monotone counter or a
 * set-membership count and the response carries asOf). Rows whose event could not be verified (event_id NULL) are never attributed to an event.
 * "Offline accepted" = an ACCEPTED record that an offline observation points at (offline_observations.checkin_record_id): the admission was
 * decided by the server's Admission Engine at sync time; a provisional local admit with any other outcome is a conflict, not a check-in.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GetCheckinAnalyticsApplicationService implements GetCheckinAnalyticsUseCase {

    private final JdbcTemplate jdbc;

    @Override
    public CheckinAnalytics getAnalytics(UUID eventId) {
        Instant asOf = Instant.now();
        Map<String, Long> byOutcome = new LinkedHashMap<>();
        jdbc.query("SELECT outcome, count(*) AS n FROM checkin_records WHERE event_id = ? GROUP BY outcome ORDER BY outcome",
                rs -> { byOutcome.put(rs.getString("outcome"), rs.getLong("n")); }, eventId);
        long attempts = byOutcome.values().stream().mapToLong(Long::longValue).sum();
        long accepted = byOutcome.getOrDefault("ACCEPTED", 0L);
        long duplicate = byOutcome.getOrDefault("DUPLICATE", 0L);

        Long uniqueAccepted = jdbc.queryForObject("SELECT count(DISTINCT ticket_id) FROM checkin_records WHERE event_id = ? AND outcome = 'ACCEPTED'", Long.class, eventId);
        // Offline-confirmed = ACCEPTED records that an observation of this event resolved to. Driven from the (small) observation set through the
        // primary key of checkin_records, never "for each accepted record, scan observations" (query-plan evidence: 06-SQL-Performance-Review.md).
        Map<UUID, Long> offlineByDevice = new LinkedHashMap<>();
        jdbc.query("""
                SELECT c.device_id, count(DISTINCT c.id) AS n FROM offline_observations o JOIN checkin_records c ON c.id = o.checkin_record_id
                WHERE o.event_id = ? AND c.event_id = ? AND c.outcome = 'ACCEPTED' GROUP BY c.device_id
                """, rs -> { offlineByDevice.put(rs.getObject("device_id", UUID.class), rs.getLong("n")); }, eventId, eventId);
        long acceptedOfflineTotal = offlineByDevice.values().stream().mapToLong(Long::longValue).sum();
        long[] elig = jdbc.queryForObject("""
                SELECT count(*), count(*) FILTER (WHERE EXISTS (SELECT 1 FROM checkin_records c
                        WHERE c.ticket_id = t.ticket_id AND c.event_id = t.event_id AND c.outcome = 'ACCEPTED'))
                FROM tickets t WHERE t.event_id = ? AND t.status = 'ISSUED'
                """, (rs, i) -> new long[]{rs.getLong(1), rs.getLong(2)}, eventId);
        BigDecimal rate = elig[0] == 0 ? null : BigDecimal.valueOf(elig[1]).divide(BigDecimal.valueOf(elig[0]), 4, RoundingMode.HALF_UP);

        List<DeviceLine> devices = jdbc.query("""
                SELECT c.device_id, d.label, d.status, d.last_seen_at, count(*) AS attempts,
                       count(*) FILTER (WHERE c.outcome = 'ACCEPTED') AS accepted,
                       count(*) FILTER (WHERE c.outcome = 'DUPLICATE') AS duplicate
                FROM checkin_records c LEFT JOIN checkin_devices d ON d.device_id = c.device_id
                WHERE c.event_id = ? GROUP BY c.device_id, d.label, d.status, d.last_seen_at ORDER BY attempts DESC, c.device_id
                """, (rs, i) -> {
            long attemptsOfDevice = rs.getLong("attempts"), ok = rs.getLong("accepted"), dup = rs.getLong("duplicate");
            java.sql.Timestamp seen = rs.getTimestamp("last_seen_at");
            UUID id = rs.getObject("device_id", UUID.class);
            return new DeviceLine(id, rs.getString("label"), rs.getString("status"),
                    seen == null ? null : seen.toInstant(), attemptsOfDevice, ok, offlineByDevice.getOrDefault(id, 0L), dup, attemptsOfDevice - ok - dup);
        }, eventId);

        OfflineSync sync = jdbc.queryForObject("""
                SELECT count(*) AS n,
                       count(*) FILTER (WHERE kind = 'ADMISSION' AND local_decision = 'PROVISIONAL_ADMIT') AS provisional,
                       count(*) FILTER (WHERE kind = 'ADMISSION' AND local_decision = 'PROVISIONAL_ADMIT' AND authoritative_outcome = 'ACCEPTED') AS confirmed,
                       count(*) FILTER (WHERE kind = 'ADMISSION' AND local_decision = 'PROVISIONAL_ADMIT' AND authoritative_outcome <> 'ACCEPTED') AS conflicts,
                       count(*) FILTER (WHERE reconciliation_status = 'AFTER_AUTHORITY') AS after_authority,
                       count(*) FILTER (WHERE reconciliation_status = 'RECOVERED_FOR_REVIEW') AS recovered,
                       count(*) FILTER (WHERE server_received_at < client_checkin_at) AS negative,
                       avg(GREATEST(0, extract(epoch FROM server_received_at - client_checkin_at))) AS avg_s,
                       percentile_cont(0.5) WITHIN GROUP (ORDER BY GREATEST(0, extract(epoch FROM server_received_at - client_checkin_at))) AS p50,
                       percentile_cont(0.95) WITHIN GROUP (ORDER BY GREATEST(0, extract(epoch FROM server_received_at - client_checkin_at))) AS p95,
                       max(GREATEST(0, extract(epoch FROM server_received_at - client_checkin_at))) AS max_s
                FROM offline_observations WHERE event_id = ?
                """, (rs, i) -> new OfflineSync(rs.getLong("n"), rs.getLong("provisional"), rs.getLong("confirmed"), rs.getLong("conflicts"),
                rs.getLong("after_authority"), rs.getLong("recovered"), rs.getLong("negative"),
                dbl(rs, "avg_s"), dbl(rs, "p50"), dbl(rs, "p95"), dbl(rs, "max_s")), eventId);

        return new CheckinAnalytics(eventId, asOf, attempts, byOutcome, accepted, uniqueAccepted == null ? 0 : uniqueAccepted, accepted - acceptedOfflineTotal, acceptedOfflineTotal, duplicate,
                attempts - accepted - duplicate, elig[0], elig[1], rate, devices, sync, false);
    }

    private static Double dbl(java.sql.ResultSet rs, String col) throws java.sql.SQLException {
        double v = rs.getDouble(col);
        return rs.wasNull() ? null : BigDecimal.valueOf(v).setScale(3, RoundingMode.HALF_UP).doubleValue();
    }
}
