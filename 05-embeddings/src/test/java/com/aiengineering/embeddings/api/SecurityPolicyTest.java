package com.aiengineering.embeddings.api;

import com.aiengineering.labguards.LabAccessFilter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The access policy this module really ships: the filter is built from the module's own {@code application.yml}, then asked about real paths.
 * The filter logic itself is tested once, in {@code 00-lab-guards}; this test only proves the module's path properties say what the page and Bruno rely on.
 */
class SecurityPolicyTest {
    private static LabAccessFilter filterWithKey() throws Exception {
        var env = new StandardEnvironment();
        for (var ps : new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))) env.getPropertySources().addFirst(ps);
        env.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("test", java.util.Map.of("lab.security.api-key", "secret-key", "lab.security.rate-limit-per-minute", "0")));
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
        for (String p : new String[]{"/vector", "/compare", "/rank", "/batch", "/dimensions", "/groups", "/index/faq/items", "/index/faq/search"}) {
            assertEquals(401, status(f, "POST", p), p);
        }
    }

    @Test
    void storedTextsAndTheCacheAreGuardedEvenThoughReadingThemIsFree() throws Exception {
        var f = filterWithKey();
        assertEquals(401, status(f, "GET", "/index"));
        assertEquals(401, status(f, "GET", "/index/faq"), "an index holds the texts people added");
        assertEquals(401, status(f, "DELETE", "/index/faq"));
        assertEquals(401, status(f, "GET", "/cache"));
        assertEquals(401, status(f, "DELETE", "/cache"), "emptying the cache makes the next calls cost money again");
        assertEquals(401, status(f, "POST", "/math"));
    }

    /**
     * A file suffix or a {@code ;} path parameter must not open an API path. The shared filter once let any path ending in .html, .js, .css
     * or .ico through, so an index named {@code notes.js} was readable and deletable without the key. The filter now opens such a suffix
     * only for a GET or HEAD directly under the root or a kit folder, and never for a URL with {@code ;} in it. Index names also have no dot
     * ({@code Inputs.name}, proven as a 400 in {@code ApiContractTest}): a second lock on the same door.
     */
    @Test
    void aFileSuffixOrAPathParameterDoesNotOpenAnApiPath() throws Exception {
        var f = filterWithKey();
        assertEquals(401, status(f, "GET", "/index/notes.js"));
        assertEquals(401, status(f, "DELETE", "/index/notes.js"));
        assertEquals(401, status(f, "POST", "/vector.html"), "a static suffix opens reading a file, never a POST");
        assertEquals(401, status(f, "GET", "/cache;.js"), "Spring would route this to /cache");
        assertEquals(401, status(f, "DELETE", "/cache;x=.css"));
        assertEquals(401, status(f, "GET", "/index;.html"));
        assertEquals(401, status(f, "GET", "/settings;.js"), "only the plain /settings is open");
    }

    @Test
    void theSettingsReadThePageAndTheToolingStayOpen() throws Exception {
        var f = filterWithKey();
        assertEquals(200, status(f, "GET", "/settings"), "model names and limits only: the page needs them to fill its model list");
        assertEquals(401, status(f, "POST", "/settings"), "open for reading only");
        for (String p : new String[]{"/", "/index.html", "/labkit/lab.js", "/trace/abc", "/actuator/health"}) assertEquals(200, status(f, "GET", p), p);
    }
}
