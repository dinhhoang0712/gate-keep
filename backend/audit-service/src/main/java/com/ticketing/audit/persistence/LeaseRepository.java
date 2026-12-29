package com.ticketing.audit.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL-backed leases (table {@code audit_leases}). A lease is acquired or renewed in ONE short statement; no database transaction is held
 * while the holder does network work. Time comes from the database, so instance clock skew cannot grant two owners at once. Each takeover
 * increments {@code fence}; a holder that was paused past its expiry finds its renewal refused and must stop writing.
 */
@Repository
public class LeaseRepository {
    /** @param owner unique per acquisition (instance id + random), never reused */
    public record Lease(String scope, String owner, long fence) {
    }

    private final JdbcTemplate jdbc;
    private final String instance;

    public LeaseRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        String host;
        try {
            host = java.net.InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            host = "audit";
        }
        this.instance = host;
    }

    /** @return the lease, or empty when another owner holds an unexpired lease on the scope */
    public Optional<Lease> tryAcquire(String scope, Duration ttl) {
        String owner = instance + "/" + UUID.randomUUID();
        List<Long> fence = jdbc.query("""
                INSERT INTO audit_leases (scope, owner, fence, acquired_at, lease_until)
                VALUES (?, ?, 1, clock_timestamp(), clock_timestamp() + make_interval(secs => ?))
                ON CONFLICT (scope) DO UPDATE SET owner = EXCLUDED.owner, fence = audit_leases.fence + 1,
                    acquired_at = EXCLUDED.acquired_at, lease_until = EXCLUDED.lease_until
                WHERE audit_leases.lease_until < clock_timestamp()
                RETURNING fence""", (rs, i) -> rs.getLong(1), scope, owner, ttl.toMillis() / 1000.0);
        return fence.isEmpty() ? Optional.empty() : Optional.of(new Lease(scope, owner, fence.get(0)));
    }

    /** Extends the lease. @return false when it was lost (expired and taken over): the caller must stop and write nothing more. */
    public boolean renew(Lease lease, Duration ttl) {
        return jdbc.update("""
                UPDATE audit_leases SET lease_until = clock_timestamp() + make_interval(secs => ?)
                WHERE scope = ? AND owner = ? AND fence = ? AND lease_until >= clock_timestamp()""",
                ttl.toMillis() / 1000.0, lease.scope(), lease.owner(), lease.fence()) == 1;
    }

    /** Releases the lease early; harmless when it is already lost. */
    public void release(Lease lease) {
        jdbc.update("UPDATE audit_leases SET lease_until = clock_timestamp() - interval '1 millisecond' WHERE scope = ? AND owner = ? AND fence = ?",
                lease.scope(), lease.owner(), lease.fence());
    }

    public static class LeaseLostException extends RuntimeException {
        public LeaseLostException(String scope) {
            super("lease lost: " + scope, null, false, false);
        }
    }
}
