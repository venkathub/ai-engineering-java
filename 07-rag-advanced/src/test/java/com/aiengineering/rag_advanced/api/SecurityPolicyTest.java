package com.aiengineering.rag_advanced.api;

import com.aiengineering.labguards.LabAccessFilter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
        for (String p : new String[]{"/documents", "/documents/sample", "/search", "/ask", "/ask/springai", "/compare", "/rewrite", "/expand", "/scoreboard"}) {
            assertEquals(401, status(f, "POST", p), p);
        }
    }

    @Test
    void theDocumentsAreGuardedEvenThoughReadingThemIsFree() throws Exception {
        var f = filterWithKey();
        assertEquals(401, status(f, "GET", "/documents"), "the list says what people put in");
        assertEquals(401, status(f, "GET", "/documents/refunds"), "a document's chunks are its text");
        assertEquals(401, status(f, "DELETE", "/documents/refunds"));
        assertEquals(401, status(f, "POST", "/chunks/preview"), "free, but still an API call");
    }

    /** A source name is part of the URL. Neither a file suffix nor a {@code ;} path parameter may open such a path; source names have no dot either. */
    @Test
    void aFileSuffixOrAPathParameterDoesNotOpenAnApiPath() throws Exception {
        var f = filterWithKey();
        assertEquals(401, status(f, "GET", "/documents/notes.js"));
        assertEquals(401, status(f, "DELETE", "/documents/notes.js"));
        assertEquals(401, status(f, "POST", "/ask.html"));
        assertEquals(401, status(f, "GET", "/documents;.js"));
        assertEquals(401, status(f, "DELETE", "/documents/refunds;x=.css"));
        assertEquals(401, status(f, "GET", "/settings;.js"), "only the plain /settings is open");
    }

    @Test
    void theSettingsTheEngineBadgeThePageAndTheToolingStayOpen() throws Exception {
        var f = filterWithKey();
        assertEquals(200, status(f, "GET", "/settings"), "defaults and limits only: the page needs them before the first call");
        assertEquals(200, status(f, "GET", "/engine"), "the engine badge reads which engine is active");
        assertEquals(401, status(f, "POST", "/settings"), "open for reading only");
        assertEquals(401, status(f, "POST", "/engine"), "switching the engine changes how every later call is made");
        for (String p : new String[]{"/", "/index.html", "/labkit/lab.js", "/llmkit/engine-picker.js", "/trace/abc", "/actuator/health"}) assertEquals(200, status(f, "GET", p), p);
    }
}
