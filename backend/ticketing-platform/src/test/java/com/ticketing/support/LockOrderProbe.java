package com.ticketing.support;

import com.fasterxml.jackson.databind.ObjectMapper;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Controlled-checkpoint lock-order evidence (BATCH-06, TC-CONC-LO-01).
 * <p>
 * A snapshot of {@code pg_locks} alone cannot prove the ORDER in which a transaction acquired its locks, so this probe forces
 * checkpoints: a separate "blocker" connection holds exactly ONE lock level; the path under test (P) is started and, because it
 * needs that level, parks as a waiter. At that moment every OTHER level is tested from a third autocommit connection with a
 * non-blocking attempt ({@code NOWAIT} / {@code pg_try_advisory_xact_lock}); a level that cannot be taken is held by P. The held
 * set at checkpoint k is therefore exactly the set of levels P acquired BEFORE k. The test asserts it equals the declared
 * acquisition sequence of the path up to k (and is monotone with the approved hierarchy). Row locks are invisible in
 * {@code pg_locks} (they live in the tuple header), which is why the NOWAIT probes are used for them; the waiter itself and the
 * advisory locks are recorded from {@code pg_locks}/{@code pg_stat_activity} into the evidence file.
 * <p>
 * Levels: G event admission gate (advisory, namespace 0x0B030001), L1 event row, L2 reservation anchor (first ticket row of the
 * reservation), T the ticket row, L5 payment row, L3 ticket-type row, L6 per-ticket advisory lock, C financial-case row (a leaf).
 * This is finite-run evidence of acquisition order on the exercised paths; it does not prove deadlock freedom in general.
 */
public final class LockOrderProbe {

    /** The approved hierarchy (L0 and A are not taken by the BATCH-06 paths); T sits with L2, C is the payment-side leaf. */
    public static final List<String> HIERARCHY = List.of("G", "L1", "L2", "T", "L5", "L3", "L6", "C");
    private static final int GATE_NAMESPACE = 0x0B03_0001;

    public record Ctx(UUID eventId, UUID reservationId, UUID ticketId, UUID ticketTypeId, UUID paymentId, UUID caseId) { }

    public record Result(String path, String blockerLevel, long pathPid, List<String> heldByPath, List<Map<String, Object>> pgLocksOfPath, String outcome) { }

    private final DataSource ds;
    private final ObjectMapper json = new ObjectMapper();

    public LockOrderProbe(DataSource ds) {
        this.ds = ds;
    }

    public static int gateKey(UUID eventId) {
        long msb = eventId.getMostSignificantBits(), lsb = eventId.getLeastSignificantBits();
        return (int) (msb ^ (msb >>> 32) ^ lsb ^ (lsb >>> 32));
    }

    /** Runs {@code action} with the blocker holding {@code level}; returns what the action already held when it parked. */
    public Result probe(String pathName, Ctx ctx, String level, Callable<Object> action) throws Exception {
        try (Connection blocker = ds.getConnection()) {
            blocker.setAutoCommit(false);
            hold(blocker, ctx, level);
            ExecutorService pool = Executors.newSingleThreadExecutor();
            Future<Object> future = pool.submit(action);
            try {
                long pid = awaitParkedWaiter(future);
                List<String> held = new ArrayList<>();
                for (String other : HIERARCHY) {
                    if (!other.equals(level) && applicable(ctx, other) && heldByAnother(ctx, other)) {
                        held.add(other);
                    }
                }
                List<Map<String, Object>> locks = pgLocksOf(pid);
                blocker.rollback();                       // release the blocker: the path proceeds and finishes
                String outcome;
                try {
                    future.get(60, TimeUnit.SECONDS);
                    outcome = "COMPLETED";
                } catch (java.util.concurrent.ExecutionException e) {
                    outcome = "REFUSED_BY_BUSINESS_RULE: " + e.getCause().getClass().getSimpleName();
                }
                return new Result(pathName, level, pid, held, locks, outcome);
            } finally {
                try { blocker.rollback(); } catch (SQLException ignore) { /* already released */ }
                pool.shutdownNow();
            }
        }
    }

    public void write(Path file, List<Result> results) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, json.writerWithDefaultPrettyPrinter().writeValueAsString(results));
    }

    // ----------------------------------------------------------------------------------------------------------------

    private boolean applicable(Ctx c, String level) {
        return switch (level) {
            case "L5" -> c.paymentId() != null;
            case "C" -> c.caseId() != null;
            case "L3" -> c.ticketTypeId() != null;
            case "T" -> ticketRowDiffersFromAnchor(c);
            default -> true;
        };
    }

    /** In a one-ticket reservation the anchor row (L2) IS the ticket row, so T is not an independent level there. */
    private boolean ticketRowDiffersFromAnchor(Ctx c) {
        try (Connection con = ds.getConnection(); PreparedStatement ps = con.prepareStatement(
                "SELECT (SELECT id FROM tickets WHERE reservation_id = ? ORDER BY id LIMIT 1) <> (SELECT id FROM tickets WHERE ticket_id = ?)")) {
            ps.setObject(1, c.reservationId());
            ps.setObject(2, c.ticketId());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getBoolean(1);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private void hold(Connection c, Ctx ctx, String level) throws SQLException {
        switch (level) {
            case "G" -> exec(c, "SELECT pg_advisory_xact_lock(?, ?)", GATE_NAMESPACE, gateKey(ctx.eventId()));
            case "L1" -> exec(c, "SELECT event_id FROM events WHERE event_id = ? FOR NO KEY UPDATE", ctx.eventId());
            case "L2" -> exec(c, "SELECT id FROM tickets WHERE reservation_id = ? ORDER BY id LIMIT 1 FOR UPDATE", ctx.reservationId());
            case "T" -> exec(c, "SELECT id FROM tickets WHERE ticket_id = ? FOR UPDATE", ctx.ticketId());
            case "L5" -> exec(c, "SELECT 1 FROM payment_requests WHERE payment_request_id = ? FOR UPDATE", ctx.paymentId());
            case "L3" -> exec(c, "SELECT 1 FROM ticket_types WHERE ticket_type_id = ? FOR UPDATE", ctx.ticketTypeId());
            case "L6" -> exec(c, "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", ctx.ticketId().toString());
            case "C" -> exec(c, "SELECT case_id FROM payment_financial_cases WHERE case_id = ? FOR UPDATE", ctx.caseId());
            default -> throw new IllegalArgumentException(level);
        }
    }

    /** true when somebody else (the path under test) holds the level: a non-blocking attempt from a fresh autocommit connection fails. */
    private boolean heldByAnother(Ctx ctx, String level) throws SQLException {
        try (Connection c = ds.getConnection()) {
            c.setAutoCommit(true);
            try {
                switch (level) {
                    case "G" -> { return !tryAdvisory(c, "SELECT pg_try_advisory_xact_lock(?, ?)", GATE_NAMESPACE, gateKey(ctx.eventId())); }
                    case "L6" -> { return !tryAdvisory(c, "SELECT pg_try_advisory_xact_lock(hashtextextended(?, 0))", ctx.ticketId().toString()); }
                    case "L1" -> exec(c, "SELECT event_id FROM events WHERE event_id = ? FOR NO KEY UPDATE NOWAIT", ctx.eventId());
                    case "L2" -> exec(c, "SELECT id FROM tickets WHERE reservation_id = ? ORDER BY id LIMIT 1 FOR UPDATE NOWAIT", ctx.reservationId());
                    case "T" -> exec(c, "SELECT id FROM tickets WHERE ticket_id = ? FOR UPDATE NOWAIT", ctx.ticketId());
                    case "L5" -> exec(c, "SELECT 1 FROM payment_requests WHERE payment_request_id = ? FOR UPDATE NOWAIT", ctx.paymentId());
                    case "L3" -> exec(c, "SELECT 1 FROM ticket_types WHERE ticket_type_id = ? FOR UPDATE NOWAIT", ctx.ticketTypeId());
                    case "C" -> exec(c, "SELECT case_id FROM payment_financial_cases WHERE case_id = ? FOR UPDATE NOWAIT", ctx.caseId());
                    default -> throw new IllegalArgumentException(level);
                }
                return false;
            } catch (SQLException e) {
                if ("55P03".equals(e.getSQLState())) {
                    return true;                              // lock_not_available
                }
                throw e;
            }
        }
    }

    private static boolean tryAdvisory(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getBoolean(1);
            }
        }
    }

    private static void exec(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, args);
            ps.execute();
        }
    }

    private static void bind(PreparedStatement ps, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            ps.setObject(i + 1, args[i]);
        }
    }

    /** Waits until exactly one backend is parked on a lock (the path under test) and returns its pid. */
    private long awaitParkedWaiter(Future<Object> future) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        try (Connection c = ds.getConnection()) {
            c.setAutoCommit(true);
            while (System.nanoTime() < deadline) {
                if (future.isDone()) {
                    throw new AssertionError("the path finished without ever waiting on the blocked level (it never takes that lock?): "
                            + describe(future));
                }
                try (PreparedStatement ps = c.prepareStatement("SELECT pid FROM pg_stat_activity WHERE datname = current_database() "
                        + "AND wait_event_type = 'Lock' AND pid <> pg_backend_pid()");
                     ResultSet rs = ps.executeQuery()) {
                    List<Long> pids = new ArrayList<>();
                    while (rs.next()) pids.add(rs.getLong(1));
                    if (pids.size() == 1) {
                        return pids.get(0);
                    }
                    if (pids.size() > 1) {
                        throw new AssertionError("more than one backend is waiting on a lock: " + pids);
                    }
                }
                Thread.sleep(25);
            }
        }
        throw new AssertionError("the path never parked on the blocked lock within 30 s");
    }

    private static String describe(Future<Object> f) {
        try { f.get(); return "completed"; } catch (Exception e) { return String.valueOf(e.getCause()); }
    }

    private List<Map<String, Object>> pgLocksOf(long pid) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT l.locktype, l.mode, l.granted, l.classid, l.objid, "
                     + "(SELECT relname FROM pg_class WHERE oid = l.relation) AS rel FROM pg_locks l WHERE l.pid = ? "
                     + "AND l.locktype NOT IN ('virtualxid') ORDER BY l.granted DESC, l.locktype, l.mode")) {
            ps.setLong(1, pid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("locktype", rs.getString("locktype"));
                    m.put("mode", rs.getString("mode"));
                    m.put("granted", rs.getBoolean("granted"));
                    if ("advisory".equals(rs.getString("locktype"))) {
                        m.put("classid", rs.getLong("classid"));
                        m.put("objid", rs.getLong("objid"));
                    }
                    m.put("relation", rs.getString("rel"));
                    out.add(m);
                }
            }
        }
        return out;
    }

    /** The levels that precede {@code level} in a declared acquisition sequence. */
    public static Set<String> before(List<String> sequence, String level) {
        Set<String> set = new LinkedHashSet<>();
        for (String s : sequence) {
            if (s.equals(level)) {
                return set;
            }
            set.add(s);
        }
        throw new IllegalArgumentException(level + " is not part of " + sequence);
    }

    /** Every held level precedes the blocked one in the approved hierarchy. */
    public static boolean monotone(Set<String> held, String blocked) {
        int k = HIERARCHY.indexOf(blocked);
        return held.stream().allMatch(h -> HIERARCHY.indexOf(h) < k);
    }
}
