package com.ticketing.shared.web;

import com.ticketing.shared.application.port.AuditPort;
import com.ticketing.shared.domain.AuditFact;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Central audit of HTTP 403 outcomes produced by Spring Security's authorization rules (the {@code AccessDeniedHandler}). These refusals happen
 * before any controller runs, so {@link AuditRefusals} cannot see them. Only MUTATING management routes that map to an approved catalog action are
 * audited (read-only routes never create events). The handler calls {@link #accessDenied} and then writes the unchanged 403; this class never
 * throws and never alters the decision: an audit failure is only counted and logged. Runs with no transaction active, so the durable write opens
 * exactly one short transaction. Payloads carry no path text, query string, IP or caller-supplied value.
 */
@Component
public class AccessDeniedAuditor {
    private static final Logger log = LoggerFactory.getLogger(AccessDeniedAuditor.class);

    private record Route(String method, Pattern path, String action, String resourceType, int idGroup, boolean idIsScope, boolean alsoScope) {
        Route(String method, Pattern path, String action, String resourceType, int idGroup, boolean idIsScope) {
            this(method, path, action, resourceType, idGroup, idIsScope, false);
        }

    }

    private static final String ID = "([0-9a-fA-F-]{36})";
    private static final List<Route> ROUTES = List.of(
            new Route("POST", Pattern.compile("^/api/event$"), "EVENT_CREATED", "EVENT", 0, false),
            new Route("PATCH", Pattern.compile("^/api/event/" + ID + "$"), "EVENT_UPDATED", "EVENT", 1, false),
            new Route("POST", Pattern.compile("^/api/event/" + ID + "/ticket-types$"), "TICKET_TYPE_CREATED", "TICKET_TYPE", 1, true),
            new Route("PATCH", Pattern.compile("^/api/event/" + ID + "/ticket-types/" + ID + "/quota$"), "TICKET_TYPE_QUOTA_CHANGED", "TICKET_TYPE", 2, false),
            new Route("PATCH", Pattern.compile("^/api/ticket/" + ID + "/status$"), "TICKET_VOIDED", "TICKET", 1, false),
            new Route("POST", Pattern.compile("^/api/manage/events/" + ID + "/coupons$"), "COUPON_CREATED", "COUPON", 1, true),
            new Route("PATCH", Pattern.compile("^/api/manage/events/" + ID + "/coupons/" + ID + "$"), "COUPON_UPDATED", "COUPON", 2, false),
            new Route("POST", Pattern.compile("^/api/manage/event-images$"), "EVENT_IMAGE_UPLOADED", "EVENT_IMAGE", 0, false),
            new Route("POST", Pattern.compile("^/api/manage/events/" + ID + "/guests$"), "GUESTS_INVITED", "EVENT", 1, false),
            new Route("POST", Pattern.compile("^/api/checkin/devices$"), "DEVICE_REGISTERED", "DEVICE", 0, false),
            new Route("PATCH", Pattern.compile("^/api/checkin/devices/" + ID + "/revoke$"), "DEVICE_REVOKED", "DEVICE", 1, false),
            new Route("GET", Pattern.compile("^/api/manage/events/" + ID + "/attendees\\.csv$"), "REPORT_EXPORTED", "REPORT_EXPORT", 1, false, true),
            new Route("GET", Pattern.compile("^/api/manage/events/" + ID + "/payments\\.csv$"), "REPORT_EXPORTED", "REPORT_EXPORT", 1, false, true),
            new Route("POST", Pattern.compile("^/api/payment/requests/" + ID + "/refund$"), "PAYMENT_REFUND_REQUESTED", "PAYMENT", 1, false),
            new Route("POST", Pattern.compile("^/api/admin/payments/financial-cases/" + ID + "/acknowledge$"), "FINANCIAL_CASE_ACKNOWLEDGED", "FINANCIAL_CASE", 1, false),
            new Route("POST", Pattern.compile("^/api/admin/payments/financial-cases/" + ID + "/dispositions$"), "FINANCIAL_CASE_DISPOSITION", "FINANCIAL_CASE", 1, false));

    /** The catalog actions this auditor can emit as DENIED (used by the catalog conformance test). */
    public static java.util.Map<String, String> routedActions() {
        var m = new java.util.LinkedHashMap<String, String>();
        ROUTES.forEach(r -> m.put(r.action(), r.resourceType()));
        return m;
    }

    private final AuditPort audit;
    private final MeterRegistry meters;

    public AccessDeniedAuditor(AuditPort audit, MeterRegistry meters) {
        this.audit = audit;
        this.meters = meters;
    }

    public void accessDenied(HttpServletRequest request) {
        try {
            String path = request.getRequestURI();
            for (Route r : ROUTES) {
                Matcher m = r.path().matcher(path);
                if (r.method().equals(request.getMethod()) && m.matches()) {
                    String id = r.idGroup() == 0 ? null : m.group(r.idGroup()).toLowerCase();
                    var builder = AuditFact.of(r.action(), "DENIED", audit.currentActor(), r.resourceType(), r.idIsScope() ? null : id).reason("ACCESS_DENIED");
                    if ((r.idIsScope() || r.alsoScope()) && id != null) {
                        builder.scope(UUID.fromString(id));
                    }
                    audit.recordDurably(builder.build());
                    return;
                }
            }
        } catch (RuntimeException e) {
            meters.counter("audit_source_write_failures_total").increment();
            log.error("Could not record an access-denied audit event: {}", e.getClass().getSimpleName());
        }
    }
}
