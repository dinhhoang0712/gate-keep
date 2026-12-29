package com.ticketing.audit;

import com.ticketing.audit.persistence.AuditPostgresSupportAccess;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.View;
import org.springframework.web.servlet.ViewResolver;
import org.springframework.web.servlet.handler.AbstractUrlHandlerMapping;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.view.xslt.XsltView;
import org.springframework.web.servlet.view.xslt.XsltViewResolver;

import java.util.Map;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BATCH-15 CVE applicability guard for this service (CVE-2026-47884 XsltView, CVE-2026-47890 SSE + view fragments; spring-webmvc 6.2.19).
 * Reads the REAL Spring context and fails the build if the service ever renders views or streams SSE. Same checks as ticketing-platform
 * ViewRenderingSurfaceIT; it does not remove the vulnerable library code.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class ViewRenderingSurfaceIT {
    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        AuditPostgresSupportAccess.register(r);
        r.add("audit.reconcile.enabled", () -> "true");
        r.add("audit.reconcile.sources.identity-service.base-url", () -> "http://127.0.0.1:1");
        r.add("audit.reconcile.sources.identity-service.credential", () -> "x".repeat(40));
        r.add("audit.reconcile.sources.ticketing-platform.base-url", () -> "http://127.0.0.1:1");
        r.add("audit.reconcile.sources.ticketing-platform.credential", () -> "y".repeat(40));
        r.add("audit.reconcile.interval", () -> "P30D");
    }

    @Autowired ApplicationContext context;

    @Test
    void noXsltOrTemplateViewIsRegistered() {
        assertThat(context.getBeansOfType(XsltViewResolver.class)).isEmpty();
        assertThat(context.getBeansOfType(XsltView.class)).isEmpty();
        Map<String, ViewResolver> resolvers = context.getBeansOfType(ViewResolver.class);
        System.out.println("B14-CVE view resolvers: " + new TreeSet<>(resolvers.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue().getClass().getSimpleName()).toList()));
        assertThat(resolvers.values()).allSatisfy(r -> assertThat(r.getClass().getName()).startsWith("org.springframework.web.servlet.view."));
    }

    @Test
    void noHandlerRendersAViewOrStreamsServerSentEventsAndOnlyStaticResourcesAreCatchAll() {
        RequestMappingHandlerMapping mapping = context.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
        int total = 0;
        for (Map.Entry<RequestMappingInfo, HandlerMethod> e : mapping.getHandlerMethods().entrySet()) {
            total++;
            HandlerMethod m = e.getValue();
            Class<?> type = m.getMethod().getReturnType();
            String where = m.getBeanType().getName() + "#" + m.getMethod().getName() + " " + e.getKey().getPatternValues();
            boolean rest = m.getBeanType().isAnnotationPresent(org.springframework.web.bind.annotation.RestController.class) || m.hasMethodAnnotation(org.springframework.web.bind.annotation.ResponseBody.class);
            boolean bootErrorPage = m.getBeanType().getName().equals("org.springframework.boot.autoconfigure.web.servlet.error.BasicErrorController");
            if (!rest) {
                System.out.println("B14-CVE non-REST handler: " + where + " returns " + type.getSimpleName());
                assertThat(m.getBeanType().getName()).as(where).matches("org\\.(springdoc|springframework\\.boot)\\..*");
            }
            if (!bootErrorPage) assertThat(ModelAndView.class.isAssignableFrom(type)).as("ModelAndView " + where).isFalse();
            assertThat(View.class.isAssignableFrom(type)).as("View " + where).isFalse();
            assertThat(ResponseBodyEmitter.class.isAssignableFrom(type)).as("SSE/emitter " + where).isFalse();
            assertThat(e.getKey().getProducesCondition().getProducibleMediaTypes()).as("produces " + where).doesNotContain(MediaType.TEXT_EVENT_STREAM);
        }
        System.out.println("B14-CVE request mappings inspected: " + total);
        assertThat(total).isGreaterThan(5);
        for (Map.Entry<String, AbstractUrlHandlerMapping> e : context.getBeansOfType(AbstractUrlHandlerMapping.class).entrySet()) {
            e.getValue().getHandlerMap().forEach((pattern, handler) -> {
                System.out.println("B14-CVE url mapping " + pattern + " -> " + handler.getClass().getSimpleName());
                assertThat(handler.getClass().getSimpleName()).as(pattern).isEqualTo("ResourceHttpRequestHandler");
            });
        }
    }
}

