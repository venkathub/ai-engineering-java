package com.aiengineering.tool_calling.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.aiengineering.labguards.LabAccessFilter;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * The access policy this module really ships: the filter is built from the module's own {@code application.yml}, then asked about real paths.
 * The filter logic itself is tested once, in {@code 00-lab-guards}; this test only proves the module's path properties say what the page and Bruno rely on.
 */
class SecurityPolicyTest {
    private static LabAccessFilter filterWithKey() throws Exception {
        var env = new StandardEnvironment();
        for (var ps : new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))) env.getPropertySources().addFirst(ps);
        env.getPropertySources().addFirst(new MapPropertySource("test", Map.of("lab.security.api-key", "secret-key", "lab.security.rate-limit-per-minute", "0")));
        return LabAccessFilter.fromEnvironment(env);
    }

    private static int status(LabAccessFilter f, String method, String path) throws Exception {
        var req = new MockHttpServletRequest(method, path);
        var res = new MockHttpServletResponse();
        f.doFilter(req, res, new MockFilterChain());
        return res.getStatus();
    }

    @Test
    void everythingThatSpendsTokensIsGuarded() throws Exception {
        var f = filterWithKey();
        for (String p : new String[]{"/ask", "/ask/springai", "/experiment"}) assertEquals(401, status(f, "POST", p), p);
    }

    /** These cost nothing, but they change orders or decide for a person. */
    @Test
    void everythingThatActsIsGuarded() throws Exception {
        var f = filterWithKey();
        assertEquals(401, status(f, "POST", "/tools/call"), "runs a tool");
        assertEquals(401, status(f, "POST", "/approvals/A-1/approve"), "runs a queued write");
        assertEquals(401, status(f, "POST", "/approvals/A-1/reject"));
        assertEquals(401, status(f, "POST", "/shop/reset"));
    }

    @Test
    void whatCustomersOrderedAndAskedForIsGuardedEvenThoughReadingItIsFree() throws Exception {
        var f = filterWithKey();
        assertEquals(401, status(f, "GET", "/shop"), "orders and addresses");
        assertEquals(401, status(f, "GET", "/approvals"));
        assertEquals(401, status(f, "GET", "/audit"), "every request with its arguments");
        assertEquals(401, status(f, "GET", "/tools"));
        assertEquals(401, status(f, "GET", "/tools/springai"));
    }

    /** An approval id is part of the URL. Neither a file suffix nor a {@code ;} path parameter may open such a path. */
    @Test
    void aFileSuffixOrAPathParameterDoesNotOpenAnApiPath() throws Exception {
        var f = filterWithKey();
        assertEquals(401, status(f, "POST", "/approvals/A-1/approve.js"));
        assertEquals(401, status(f, "POST", "/approvals/A-1.css/approve"));
        assertEquals(401, status(f, "POST", "/ask.html"));
        assertEquals(401, status(f, "GET", "/audit;.js"));
        assertEquals(401, status(f, "GET", "/shop;x=.css"));
        assertEquals(401, status(f, "GET", "/settings;.js"), "only the plain /settings is open");
    }

    @Test
    void theSettingsTheEngineBadgeThePageAndTheToolingStayOpen() throws Exception {
        var f = filterWithKey();
        assertEquals(200, status(f, "GET", "/settings"), "limits only: the page needs them before the first call");
        assertEquals(200, status(f, "GET", "/engine"), "the engine badge reads which engine is active");
        assertEquals(401, status(f, "POST", "/settings"), "open for reading only");
        assertEquals(401, status(f, "POST", "/engine"), "switching the engine changes how every later call is made");
        for (String p : new String[]{"/", "/index.html", "/labkit/lab.js", "/llmkit/engine-picker.js", "/trace/abc", "/actuator/health"}) assertEquals(200, status(f, "GET", p), p);
    }
}
