package com.ticketing.checkin.infrastructure.persistence;

import com.ticketing.checkin.application.port.OfflineAuthorityPort;
import com.ticketing.checkin.domain.model.OfflineAuthorityState;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** JDBC adapter for offline authority. Gate namespace/key derivation must stay identical to catalog's EventRepositoryAdapter and the scan path. */
// Class-level @Transactional (BATCH-14, same rule as BATCH-07): JDBC must share the request's connection. Open-in-view pins one per
// request, so an adapter call outside a transaction takes a SECOND connection and 10 concurrent syncs exhaust the pool of 10 (30 s stall, then 500).
@org.springframework.transaction.annotation.Transactional
@Component
@RequiredArgsConstructor
public class OfflineAuthorityJdbcAdapter implements OfflineAuthorityPort {

    private static final int GATE_NAMESPACE = 0x0B03_0001;
    private static final String COLUMNS = "designation_id, event_id, device_id, authority_epoch, state, resolution, granted_at, activated_at, state_changed_at";

    private final JdbcTemplate jdbc;

    @Value("${ticketing.catalog.event-admission-gate:shared}")
    private String gateMode = "shared";

    @Override
    public boolean gateProvidesLocking() {
        return !"off".equals(gateMode == null ? "shared" : gateMode.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    public Optional<String> lockEventForOfflineAuthority(UUID eventId) {
        long msb = eventId.getMostSignificantBits();
        long lsb = eventId.getLeastSignificantBits();
        int key = (int) (msb ^ (msb >>> 32) ^ lsb ^ (lsb >>> 32));
        jdbc.query("SELECT pg_advisory_xact_lock(?, ?)", ps -> { ps.setInt(1, GATE_NAMESPACE); ps.setInt(2, key); }, rs -> null); // G exclusive
        return jdbc.query("SELECT status FROM events WHERE event_id = ? FOR SHARE", (rs, i) -> rs.getString(1), eventId).stream().findFirst(); // L1
    }

    @Override
    public Optional<DeviceFacts> lockDevice(UUID deviceId) {
        return jdbc.query("SELECT status, event_id FROM checkin_devices WHERE device_id = ? FOR SHARE",
                (rs, i) -> new DeviceFacts(rs.getString(1), rs.getObject(2, UUID.class)), deviceId).stream().findFirst();
    }

    @Override
    public boolean hasOpenDesignation(UUID eventId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM offline_designations WHERE event_id = ? AND state <> 'CLOSED')", Boolean.class, eventId));
    }

    @Override
    public int nextEpoch(UUID eventId) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(authority_epoch), 0) + 1 FROM offline_designations WHERE event_id = ?", Integer.class, eventId);
    }

    @Override
    public Designation insertGranted(UUID eventId, UUID deviceId, int epoch, String grantedBy, Instant now) {
        return jdbc.query("INSERT INTO offline_designations (event_id, device_id, authority_epoch, state, granted_by, granted_at, state_changed_at) "
                        + "VALUES (?, ?, ?, 'GRANTED', ?, ?, ?) RETURNING " + COLUMNS,
                (rs, i) -> map(rs), eventId, deviceId, epoch, grantedBy, Timestamp.from(now), Timestamp.from(now)).getFirst();
    }

    @Override
    public Optional<Designation> find(UUID designationId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM offline_designations WHERE designation_id = ?", (rs, i) -> map(rs), designationId).stream().findFirst();
    }

    @Override
    public Optional<Designation> findForUpdate(UUID designationId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM offline_designations WHERE designation_id = ? FOR UPDATE", (rs, i) -> map(rs), designationId).stream().findFirst();
    }

    @Override
    public Designation updateState(UUID designationId, OfflineAuthorityState state, Instant now) {
        return jdbc.query("UPDATE offline_designations SET state = ?, state_changed_at = ?, "
                        + "activated_at = CASE WHEN ? = 'ACTIVE' THEN ? ELSE activated_at END WHERE designation_id = ? RETURNING " + COLUMNS,
                (rs, i) -> map(rs), state.name(), Timestamp.from(now), state.name(), Timestamp.from(now), designationId).getFirst();
    }

    @Override
    public Designation close(UUID designationId, String resolution, String evidenceKind, String evidenceRef, String closedBy, Instant now) {
        return jdbc.query("UPDATE offline_designations SET state = 'CLOSED', resolution = ?, closure_evidence_kind = ?, closure_evidence_ref = ?, "
                        + "closed_by = ?, closed_at = ?, state_changed_at = ? WHERE designation_id = ? RETURNING " + COLUMNS,
                (rs, i) -> map(rs), resolution, evidenceKind, evidenceRef, closedBy, Timestamp.from(now), Timestamp.from(now), designationId).getFirst();
    }

    @Override
    public Snapshot createSnapshot(UUID designationId, UUID eventId, Instant now) {
        int version = jdbc.queryForObject("SELECT COALESCE(MAX(version), 0) + 1 FROM offline_snapshots WHERE designation_id = ?", Integer.class, designationId);
        // Deny list = every ticket of the event that is not (or is no longer) freely admissible: held/voided rows and non-ISSUED, non-RESERVED states.
        List<Object[]> denied = jdbc.query("""
                SELECT ticket_id, MIN(reason) FROM (
                    SELECT t.ticket_id, 'USAGE_HOLD' AS reason FROM tickets t JOIN voided_tickets v ON v.ticket_id = t.ticket_id WHERE t.event_id = ?
                    UNION ALL
                    SELECT ticket_id, 'STATUS_' || status FROM tickets WHERE event_id = ? AND status IN ('VOID', 'REFUNDED', 'TRANSFERRED', 'CANCELLED')
                ) d GROUP BY ticket_id ORDER BY ticket_id
                """, (rs, i) -> new Object[]{rs.getObject(1, UUID.class), rs.getString(2)}, eventId, eventId);
        String digest = sha256(denied.stream().map(d -> d[0] + ":" + d[1]).toList());
        UUID snapshotId = jdbc.queryForObject("INSERT INTO offline_snapshots (designation_id, version, event_id, created_at, denied_count, deny_digest) "
                + "VALUES (?, ?, ?, ?, ?, ?) RETURNING snapshot_id", UUID.class, designationId, version, eventId, Timestamp.from(now), denied.size(), digest);
        for (Object[] d : denied) {
            jdbc.update("INSERT INTO offline_snapshot_denied (snapshot_id, ticket_id, reason) VALUES (?, ?, ?)", snapshotId, d[0], d[1]);
        }
        return new Snapshot(snapshotId, designationId, version, denied.size(), digest, denied.stream().map(d -> (UUID) d[0]).toList());
    }

    @Override
    public Optional<Snapshot> latestSnapshot(UUID designationId) {
        return jdbc.query("SELECT snapshot_id, version, denied_count, deny_digest FROM offline_snapshots WHERE designation_id = ? ORDER BY version DESC LIMIT 1",
                (rs, i) -> {
                    UUID id = rs.getObject(1, UUID.class);
                    List<UUID> ids = jdbc.queryForList("SELECT ticket_id FROM offline_snapshot_denied WHERE snapshot_id = ? ORDER BY ticket_id", UUID.class, id);
                    return new Snapshot(id, designationId, rs.getInt(2), rs.getInt(3), rs.getString(4), ids);
                }, designationId).stream().findFirst();
    }

    private static Designation map(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp activated = rs.getTimestamp("activated_at");
        return new Designation(rs.getObject("designation_id", UUID.class), rs.getObject("event_id", UUID.class), rs.getObject("device_id", UUID.class),
                rs.getInt("authority_epoch"), OfflineAuthorityState.valueOf(rs.getString("state")), rs.getString("resolution"),
                rs.getTimestamp("granted_at").toInstant(), activated == null ? null : activated.toInstant(), rs.getTimestamp("state_changed_at").toInstant());
    }

    private static String sha256(List<String> lines) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (String l : lines) {
                md.update((l + "\n").getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public boolean hasCloseCandidateBatch(UUID designationId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM offline_sync_batches WHERE designation_id = ? AND closing AND close_candidate)", Boolean.class, designationId));
    }

    @Override
    public DesignationPage list(UUID eventId, OfflineAuthorityState state, int page, int size) {
        String where = " WHERE (?::uuid IS NULL OR event_id = ?::uuid) AND (?::text IS NULL OR state = ?::text)";
        String stateName = state == null ? null : state.name();
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM offline_designations" + where, Long.class, eventId, eventId, stateName, stateName);
        List<Designation> rows = jdbc.query("SELECT " + COLUMNS + " FROM offline_designations" + where
                        + " ORDER BY granted_at DESC, designation_id DESC LIMIT ? OFFSET ?",
                (rs, i) -> map(rs), eventId, eventId, stateName, stateName, size, (long) page * size);
        return new DesignationPage(rows, total == null ? 0 : total);
    }

    @Override
    public Optional<String> deviceStatusOf(UUID designationId) {
        return jdbc.query("SELECT d.status FROM checkin_devices d JOIN offline_designations o ON o.device_id = d.device_id WHERE o.designation_id = ?",
                (rs, i) -> rs.getString(1), designationId).stream().findFirst();
    }
}
