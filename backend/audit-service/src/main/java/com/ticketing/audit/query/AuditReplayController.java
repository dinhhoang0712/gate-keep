package com.ticketing.audit.query;

import com.ticketing.audit.security.SelfAuditRecorder;
import com.ticketing.audit.reconcile.ReplayService;
import com.ticketing.audit.security.AdminAuthorityFilter;
import com.ticketing.audit.security.CurrentAuthority;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Operator-requested replay of events reconciliation proved MISSING_IN_CENTRAL (doc 17, doc 28). It copies an audit record from its source into the
 * central store through the standard ingestion pipeline; it never repeats a business mutation and never touches conflicts or orphans. Recorded as
 * AUDIT_REPLAY_REQUESTED BEFORE any replay starts (fail closed). One replay at a time (409); more than the bound is 422.
 */
@RestController
@RequestMapping(value = "/api/admin/audit", produces = MediaType.APPLICATION_JSON_VALUE)
public class AuditReplayController {
    public record ReplayRequest(List<String> eventIds) {
    }

    private final ObjectProvider<ReplayService> replay;
    private final AuditQueryProperties props;
    private final SelfAuditRecorder selfAudit;
    private final MeterRegistry meters;

    public AuditReplayController(ObjectProvider<ReplayService> replay, AuditQueryProperties props, SelfAuditRecorder selfAudit, MeterRegistry meters) {
        this.replay = replay;
        this.props = props;
        this.selfAudit = selfAudit;
        this.meters = meters;
    }

    @PostMapping(value = "/replay", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> replay(@RequestBody ReplayRequest body, HttpServletRequest request) {
        if (body == null || body.eventIds() == null || body.eventIds().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
        }
        if (body.eventIds().size() > props.getMaxReplayIds()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REPLAY_TOO_LARGE");
        }
        LinkedHashSet<UUID> ids = new LinkedHashSet<>();
        for (String s : body.eventIds()) {
            try {
                ids.add(UUID.fromString(s));
            } catch (RuntimeException e) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ID");
            }
        }
        ReplayService service = replay.getIfAvailable();
        if (service == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "REPLAY_UNAVAILABLE"); // reconciliation (and its source credentials) is not enabled
        }
        try {
            CurrentAuthority actor = (CurrentAuthority) request.getAttribute(AdminAuthorityFilter.ACTOR_ATTRIBUTE);
            UUID replayId = UUID.randomUUID();
            try {
                selfAudit.record(SelfAuditRecorder.REPLAY, "SUCCESS", null, actor, replayId.toString(), Map.of("requested_count", ids.size()));
            } catch (RuntimeException e) {
                meters.counter("audit_query_self_audit_failed_total").increment();
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SELF_AUDIT_UNAVAILABLE");
            }
            Map<String, String> results;
            try {
                results = service.replayEvents(new ArrayList<>(ids)); // the replay lease is cross-instance: a second replay anywhere is a 409
            } catch (ReplayService.ReplayBusyException busy) {
                throw new ApiException(HttpStatus.CONFLICT, "REPLAY_ALREADY_RUNNING");
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("replayId", replayId.toString());
            out.put("requested", ids.size());
            out.put("results", results);
            return out;
        } finally {
            // nothing to release here: the lease is released by ReplayService
        }
    }
}
