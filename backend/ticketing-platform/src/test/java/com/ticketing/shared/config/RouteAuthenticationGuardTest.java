package com.ticketing.shared.config;

import com.ticketing.shared.web.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Import;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Comparator;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OBS-01 guard. SecurityConfig ends in {@code anyRequest().permitAll()}, so a new controller route without a matcher is public by accident.
 * This enumerates every real request mapping of the app's controllers (RequestMappingHandlerMapping over the scanned controller classes,
 * not instantiated) and sends each one anonymously through the REAL SecurityConfig filter chain. A route answered with anything other than
 * 401 is reachable without authentication and must be in {@link #PUBLIC}, which mirrors readiness-register R2 (public / device-key / HMAC routes).
 * Security runs before dispatch, so the probe context needs no controller beans.
 */
@WebMvcTest(controllers = RouteAuthenticationGuardTest.Probe.class)
@Import({com.ticketing.support.AuditWebTestConfig.class, SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class,
        com.ticketing.shared.web.ratelimit.InMemoryRateLimiter.class,
        com.ticketing.shared.security.CurrentAuthorityTestConfiguration.class, RouteAuthenticationGuardTest.Probe.class})
class RouteAuthenticationGuardTest {

    @RestController
    static class Probe {
        @GetMapping("/__probe")
        String probe() {
            return "ok";
        }
    }

    /** Known public routes (readiness-register R2): browse, JWKS, VNPay IPN (HMAC), device-key check-in, view counter, audit-source (own credential). */
    private static final Set<String> PUBLIC = Set.of(
            "GET /api/event",
            "GET /api/event/{}",
            "GET /api/event/{}/ticket-types",
            "GET /api/ticket-types/{}/quote",
            "GET /api/event-images/{}",
            "GET /.well-known/jwks.json",
            "GET /api/payment/vnpay/ipn",
            "POST /api/event/{}/views",
            "POST /api/checkin",
            "POST /api/checkin/batch",
            "POST /api/checkin/offline/sync",
            "POST /api/checkin/offline/authority",
            "POST /api/checkin/offline/lease",
            "POST /api/checkin/offline/bundle",
            "GET /api/checkin/device/session",
            "GET /api/checkin/device/records");

    @Autowired MockMvc mvc;

    @Test
    void everyRouteOutsideTheKnownPublicListRequiresAuthentication() throws Exception {
        Set<String> all = new TreeSet<>(), reachable = new TreeSet<>();
        for (RequestMappingInfo info : realMappings()) {
            var methods = info.getMethodsCondition().getMethods();
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                for (String method : methods.isEmpty() ? Set.of("GET") : methods.stream().map(Enum::name).toList()) {
                    String key = method + " " + pattern.replaceAll("\\{[^/}]*}", "{}");
                    if (key.equals("GET /__probe")) {
                        continue; // this test's own stub, not an app route
                    }
                    all.add(key);
                    int status = mvc.perform(MockMvcRequestBuilders.request(HttpMethod.valueOf(method),
                                    pattern.replaceAll("\\{[^/}]*}", UUID.randomUUID().toString())))
                            .andReturn().getResponse().getStatus();
                    if (status != 401) {
                        reachable.add(key + " -> " + status);
                    }
                }
            }
        }
        assertThat(all).as("controller mappings discovered").hasSizeGreaterThan(40);
        Set<String> unexpected = new TreeSet<>();
        for (String r : reachable) {
            String key = r.substring(0, r.indexOf(" ->"));
            if (!PUBLIC.contains(key) && !key.contains(" /internal/audit-source/")) {
                unexpected.add(r);
            }
        }
        assertThat(unexpected).as("routes reachable WITHOUT authentication that are not in the known-public list "
                + "(add a SecurityConfig matcher, or consciously extend PUBLIC)").isEmpty();
        assertThat(all).as("PUBLIC must only name routes that still exist").containsAll(PUBLIC);
    }

    private static Set<RequestMappingInfo> realMappings() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        scanner.addIncludeFilter(new AnnotationTypeFilter(org.springframework.stereotype.Controller.class));
        try (var ctx = new GenericWebApplicationContext(new MockServletContext())) {
            for (var bd : scanner.findCandidateComponents("com.ticketing")) {
                bd.setLazyInit(true);
                ((BeanDefinitionRegistry) ctx).registerBeanDefinition(bd.getBeanClassName(), bd);
            }
            ctx.registerBean("handlerMapping", RequestMappingHandlerMapping.class);
            ctx.refresh();
            Set<RequestMappingInfo> infos = new TreeSet<>(Comparator.comparing(RequestMappingInfo::toString));
            infos.addAll(ctx.getBean(RequestMappingHandlerMapping.class).getHandlerMethods().keySet());
            return infos;
        }
    }
}
