package com.ticketing;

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
 * BATCH-14 CVE applicability guard (CVE-2026-47884 XsltView path limitation, CVE-2026-47890 SSE + view fragments; spring-webmvc 6.2.19,
 * fixed only in 7.0.9). Both are exploitable only when the application renders views (XSLT view with a "/**" view mapping, or view
 * fragments over SSE). This reads the REAL running context and fails the build if EventHub ever starts to render views or stream SSE,
 * so the NOT_AFFECTED assessment cannot silently stop being true. It does not remove the vulnerable library code.
 */
class ViewRenderingSurfaceIT extends Batch04ItSupport {

    @Autowired ApplicationContext context;

    @Test
    void noXsltViewResolverOrViewBeanAndNoTemplateEngineIsRegistered() {
        assertThat(context.getBeansOfType(XsltViewResolver.class)).isEmpty();
        assertThat(context.getBeansOfType(XsltView.class)).isEmpty();
        Map<String, ViewResolver> resolvers = context.getBeansOfType(ViewResolver.class);
        System.out.println("B14-CVE view resolvers: " + new TreeSet<>(resolvers.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue().getClass().getSimpleName()).toList()));
        // only Spring Boot's own defaults may exist; any template-engine resolver (thymeleaf/freemarker/mustache/groovy/jsp) is a change that needs a CVE re-assessment
        assertThat(resolvers.values()).allSatisfy(r -> assertThat(r.getClass().getName()).startsWith("org.springframework.web.servlet.view.")
                .doesNotContain("xslt"));
        assertThat(context.getBeansOfType(View.class).values()).allSatisfy(v -> assertThat(v.getClass().getName()).doesNotContain("Xslt"));
    }

    @Test
    void noRequestHandlerRendersAViewOrStreamsServerSentEvents() {
        RequestMappingHandlerMapping mapping = context.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
        int total = 0;
        for (Map.Entry<RequestMappingInfo, HandlerMethod> e : mapping.getHandlerMethods().entrySet()) {
            total++;
            HandlerMethod m = e.getValue();
            Class<?> type = m.getMethod().getReturnType();
            String where = m.getBeanType().getName() + "#" + m.getMethod().getName() + " " + e.getKey().getPatternValues();
            boolean restBody = m.getBeanType().isAnnotationPresent(org.springframework.web.bind.annotation.RestController.class)
                    || m.hasMethodAnnotation(org.springframework.web.bind.annotation.ResponseBody.class);
            if (!restBody) {
                // the only non-@RestController handlers allowed are third-party (springdoc / actuator infrastructure) that redirect, never an XSLT view
                System.out.println("B14-CVE non-REST handler: " + where + " returns " + type.getSimpleName());
                assertThat(m.getBeanType().getName()).as(where).matches("org\\.(springdoc|springframework\\.boot)\\..*");
            }
            // Spring Boot's own BasicErrorController#errorHtml (GET /error, text/html) is the single allowed ModelAndView: it renders the
            // built-in "error" bean view, never an XSLT view (asserted by the resolver test above).
            boolean bootErrorPage = m.getBeanType().getName().equals("org.springframework.boot.autoconfigure.web.servlet.error.BasicErrorController");
            if (!bootErrorPage) assertThat(ModelAndView.class.isAssignableFrom(type)).as("ModelAndView " + where).isFalse();
            assertThat(View.class.isAssignableFrom(type)).as("View " + where).isFalse();
            assertThat(ResponseBodyEmitter.class.isAssignableFrom(type)).as("SSE/emitter " + where).isFalse();
            assertThat(e.getKey().getProducesCondition().getProducibleMediaTypes()).as("produces " + where).doesNotContain(MediaType.TEXT_EVENT_STREAM);
        }
        System.out.println("B14-CVE request mappings inspected: " + total);
        assertThat(total).isGreaterThan(50);
    }

    @Test
    void theOnlyCatchAllUrlMappingsAreStaticResourcesNotViews() {
        for (Map.Entry<String, AbstractUrlHandlerMapping> e : context.getBeansOfType(AbstractUrlHandlerMapping.class).entrySet()) {
            Map<String, Object> handlers = e.getValue().getHandlerMap();
            System.out.println("B14-CVE url mapping " + e.getKey() + " -> " + new TreeSet<>(handlers.entrySet().stream()
                    .map(h -> h.getKey() + "=" + h.getValue().getClass().getSimpleName()).toList()));
            handlers.forEach((pattern, handler) -> assertThat(handler.getClass().getSimpleName()).as(pattern)
                    .isIn("ResourceHttpRequestHandler", "ParameterizableViewController", "Object").isNotEqualTo("ViewControllerMapping"));
            handlers.forEach((pattern, handler) -> assertThat(handler.getClass().getSimpleName()).as(pattern).isNotEqualTo("ParameterizableViewController"));
        }
    }
}
