package com.ticketing.checkin.infrastructure.persistence;

import com.ticketing.checkin.application.port.ListCheckinRecordsUseCase;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Read-only queries over the append-only {@code checkin_records}; device rows that never authenticated carry no device. */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CheckinHistoryJdbcAdapter implements ListCheckinRecordsUseCase {

    private static final int MAX_SIZE = 100;
    private final JdbcTemplate jdbc;

    private static Row row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        int entry = rs.getInt("entry_no");
        Integer entryNo = rs.wasNull() ? null : entry;
        return new Row(rs.getLong("id"), rs.getObject("ticket_id", UUID.class), rs.getObject("event_id", UUID.class),
                rs.getObject("device_id", UUID.class), rs.getString("label"), rs.getString("outcome"), entryNo,
                rs.getTimestamp("server_received_at").toInstant(), rs.getString("detail"));
    }

    @Override
    public Page listForEvent(UUID eventId, String outcome, UUID deviceId, Instant from, Instant to, int page, int size) {
        int s = Math.min(Math.max(size, 1), MAX_SIZE);
        int p = Math.max(page, 0);
        StringBuilder where = new StringBuilder(" WHERE r.event_id = ?");
        List<Object> args = new ArrayList<>(List.of(eventId));
        if (outcome != null && !outcome.isBlank()) { where.append(" AND r.outcome = ?"); args.add(outcome); }
        if (deviceId != null) { where.append(" AND r.device_id = ?"); args.add(deviceId); }
        if (from != null) { where.append(" AND r.server_received_at >= ?"); args.add(Timestamp.from(from)); }
        if (to != null) { where.append(" AND r.server_received_at < ?"); args.add(Timestamp.from(to)); }
        Long total = jdbc.queryForObject("SELECT count(*) FROM checkin_records r" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(s); pageArgs.add((long) p * s);
        List<Row> items = jdbc.query("SELECT r.*, d.label FROM checkin_records r LEFT JOIN checkin_devices d ON d.device_id = r.device_id"
                + where + " ORDER BY r.server_received_at DESC, r.id DESC LIMIT ? OFFSET ?", CheckinHistoryJdbcAdapter::row, pageArgs.toArray());
        return new Page(items, p, s, total == null ? 0 : total);
    }

    @Override
    public List<Row> recentForDevice(UUID deviceId, int limit) {
        return jdbc.query("SELECT r.*, d.label FROM checkin_records r LEFT JOIN checkin_devices d ON d.device_id = r.device_id "
                + "WHERE r.device_id = ? ORDER BY r.server_received_at DESC, r.id DESC LIMIT ?", CheckinHistoryJdbcAdapter::row,
                deviceId, Math.min(Math.max(limit, 1), 50));
    }

    @Override
    public Optional<DeviceSession> sessionFor(UUID deviceId) {
        return jdbc.query("SELECT d.device_id, d.label, d.status, d.event_id, e.name AS event_name, e.status AS event_status, d.last_seen_at "
                        + "FROM checkin_devices d LEFT JOIN events e ON e.event_id = d.event_id WHERE d.device_id = ?",
                (rs, i) -> new DeviceSession(rs.getObject("device_id", UUID.class), rs.getString("label"), rs.getString("status"),
                        rs.getObject("event_id", UUID.class), rs.getString("event_name"), rs.getString("event_status"),
                        rs.getTimestamp("last_seen_at") == null ? null : rs.getTimestamp("last_seen_at").toInstant()), deviceId)
                .stream().findFirst();
    }
}
