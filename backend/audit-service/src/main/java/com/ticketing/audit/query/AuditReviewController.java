package com.ticketing.audit.query;

import com.ticketing.audit.security.AdminAuthorityFilter;
import com.ticketing.audit.security.CurrentAuthority;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Non-destructive discrepancy review (WP12-09 closure of WP12-08). An administrator may mark an OPEN reconciliation item INVESTIGATING or
 * ACKNOWLEDGED with a justification. The review is a NEW append-only row naming the reviewer; the item, the audit events and the source evidence
 * are never changed, closed, deleted or overwritten by a review. Only reconciliation itself (a later match or a replay) can close an item.
 */
@RestController
@RequestMapping(value = "/api/admin/audit/reconciliation/items", produces = MediaType.APPLICATION_JSON_VALUE)
public class AuditReviewController {
    public record ReviewRequest(String status, String justification) {
    }

    private final JdbcTemplate jdbc;
    private final MeterRegistry meters;

    public AuditReviewController(JdbcTemplate jdbc, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.meters = meters;
    }

    @PostMapping(value = "/{itemId}/reviews", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> review(@PathVariable("itemId") long itemId, @RequestBody ReviewRequest body, HttpServletRequest request) {
        if (body == null || body.status() == null || !(body.status().equals("INVESTIGATING") || body.status().equals("ACKNOWLEDGED"))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
        }
        String justification = body.justification() == null ? "" : body.justification().strip();
        if (justification.length() < 10 || justification.length() > 1000 || justification.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n')) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_JUSTIFICATION");
        }
        CurrentAuthority actor = (CurrentAuthority) request.getAttribute(AdminAuthorityFilter.ACTOR_ATTRIBUTE);
        if (actor == null || actor.userId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN"); // a review must name a stable reviewer
        }
        Boolean open = jdbc.query("SELECT closed_at IS NULL FROM audit_reconciliation_items WHERE item_id = ?", rs -> rs.next() ? rs.getBoolean(1) : null, itemId);
        if (open == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ITEM_NOT_FOUND");
        }
        if (!open) {
            throw new ApiException(HttpStatus.CONFLICT, "ITEM_ALREADY_CLOSED"); // reconciliation already resolved it; nothing left to review
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("INSERT INTO audit_discrepancy_reviews (review_id, item_id, status, justification, reviewer_user_id) VALUES (?,?,?,?,?)",
                    id, itemId, body.status(), justification, actor.userId());
        } catch (DataAccessException e) {
            meters.counter("audit_review_failed_total").increment();
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "REVIEW_UNAVAILABLE");
        }
        meters.counter("audit_review_total", "status", body.status()).increment();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reviewId", id.toString());
        out.put("itemId", itemId);
        out.put("status", body.status());
        out.put("itemChanged", false);
        return out;
    }

    @GetMapping("/{itemId}/reviews")
    public Map<String, Object> reviews(@PathVariable("itemId") long itemId) {
        Boolean exists = jdbc.query("SELECT true FROM audit_reconciliation_items WHERE item_id = ?", rs -> rs.next() ? Boolean.TRUE : null, itemId);
        if (exists == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ITEM_NOT_FOUND");
        }
        List<Map<String, Object>> rows = jdbc.query("""
                SELECT review_id, status, justification, reviewer_user_id, reviewed_at FROM audit_discrepancy_reviews WHERE item_id = ?
                ORDER BY reviewed_at DESC, review_id LIMIT 200""", (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("reviewId", rs.getObject("review_id", UUID.class).toString());
            m.put("status", rs.getString("status"));
            m.put("justification", rs.getString("justification"));
            m.put("reviewerUserId", rs.getObject("reviewer_user_id", UUID.class).toString());
            m.put("reviewedAt", rs.getTimestamp("reviewed_at").toInstant().toString());
            return m;
        }, itemId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("itemId", itemId);
        out.put("reviews", rows);
        return out;
    }
}
