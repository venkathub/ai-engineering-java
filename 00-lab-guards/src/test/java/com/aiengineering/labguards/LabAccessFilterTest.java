package com.aiengineering.labguards;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The filter driven directly with mock requests: no server, no network. */
class LabAccessFilterTest {
    record Result(int status, String body, String retryAfter, String contentType, boolean reachedController) {}

    static Result call(LabAccessFilter f, String method, String path, String key, String remote) throws Exception {
        var req = new MockHttpServletRequest(method, path);
        req.setRemoteAddr(remote);
        if (key != null) req.addHeader(LabAccessFilter.KEY_HEADER, key);
        var res = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        f.doFilter(req, res, chain);
        return new Result(res.getStatus(), res.getContentAsString(), res.getHeader("Retry-After"), res.getContentType(), chain.getRequest() != null);
    }

    static Result call(LabAccessFilter f, String path, String key, String remote) throws Exception {
        return call(f, "GET", path, key, remote);
    }

    @Test
    void guardEverythingModeKeepsThePageAndToolingOpen() throws Exception {
        var f = new LabAccessFilter("secret-key", 0, List.of(), List.of("/engine"));
        for (String open : new String[]{"/", "/index.html", "/app.js", "/lab.css", "/favicon.ico", "/trace/abc", "/actuator/health", "/labkit/lab.js", "/engine"}) {
            assertEquals(200, call(f, open, null, "1.1.1.1").status(), open + " must stay open");
        }
        for (String guarded : new String[]{"/summarize", "/prompts/render", "/classify", "/anything/else"}) {
            assertEquals(401, call(f, guarded, null, "1.1.1.1").status(), guarded + " must need the key");
        }
    }

    @Test
    void aStaticFileSuffixDoesNotOpenAnApiPath() throws Exception {
        var f = new LabAccessFilter("secret-key", 0);
        String[][] guarded = {{"DELETE", "/conversations/x.js"}, {"GET", "/conversations/x.js"}, {"GET", "/index/notes.js"}, {"GET", "/index/notes.css"},
                {"GET", "/a/b/c.ico"}, {"POST", "/anything.html"}, {"POST", "/index.html"}, {"DELETE", "/labkit/lab.js"}, {"PUT", "/llmkit/engine-picker.js"},
                {"GET", "/labkit/anything"}, {"GET", "/labkit/deeper/lab.js"}, {"GET", "/actuators"}};
        for (String[] g : guarded) {
            var r = call(f, g[0], g[1], null, "1.1.1.1");
            assertEquals(401, r.status(), g[0] + " " + g[1] + " must need the key");
            assertFalse(r.reachedController(), g[0] + " " + g[1] + " must not reach the controller");
        }
        String[][] open = {{"GET", "/"}, {"GET", "/index.html"}, {"HEAD", "/index.html"}, {"GET", "/labkit/lab.js"}, {"GET", "/labkit/lab.css"},
                {"GET", "/llmkit/engine-picker.js"}, {"GET", "/llmkit/provider-picker.js"}, {"GET", "/favicon.ico"}, {"GET", "/actuator/health"},
                {"GET", "/actuator"}, {"GET", "/trace/abc"}};
        for (String[] o : open) assertEquals(200, call(f, o[0], o[1], null, "1.1.1.1").status(), o[0] + " " + o[1] + " must stay open");
        assertEquals(200, call(f, "DELETE", "/conversations/x.js", "secret-key", "1.1.1.1").status(), "the key still opens the API path");
    }

    @Test
    void aPathThatIsNotPlainIsNeverTreatedAsOpen() throws Exception {
        var everything = new LabAccessFilter("secret-key", 0, List.of(), List.of("/engine"));
        for (String p : new String[]{"/memory;.js", "/conversations;x=.js", "/engine;x", "/labkit/../conversations", "/labkit/%2e%2e/memory.js",
                "/trace/../memory", "/actuator/../memory", "/actuator/..;/memory", "//memory.js", "/./memory.js", "/%6Demory.js", "/memory.js%3F"}) {
            assertEquals(401, call(everything, p, null, "1.1.1.1").status(), p + " must need the key");
        }
        var listed = new LabAccessFilter("secret-key", 0, List.of("/chat", "/lab/"), List.of());
        for (String p : new String[]{"/chat;x", "/x/../chat", "/%63hat", "//chat", "/lab;x/model", "/./lab/model"}) {
            assertEquals(401, call(listed, p, null, "1.1.1.1").status(), p + " must need the key");
        }
        String veryLong = "/a".repeat(50_000) + ";.js";
        assertEquals(401, call(everything, veryLong, null, "1.1.1.1").status(), "a very long path is judged without failing");
    }

    @Test
    void anOpenGetPathIsOpenOnlyForGet() throws Exception {
        var f = new LabAccessFilter("secret-key", 0, List.of(), List.of("/engine"));
        assertEquals(200, call(f, "GET", "/engine", null, "1.1.1.1").status());
        assertEquals(401, call(f, "POST", "/engine", null, "1.1.1.1").status());
        assertEquals(200, call(f, "POST", "/engine", "secret-key", "1.1.1.1").status());
    }

    @Test
    void guardedPathsModeGuardsOnlyThosePathsAndWhatIsBelowThem() throws Exception {
        var f = new LabAccessFilter("secret-key", 0, List.of("/chat", "/lab/"), List.of());
        for (String guarded : new String[]{"/chat", "/chat/stream", "/lab/model", "/lab/engine"}) {
            assertEquals(401, call(f, guarded, null, "1.1.1.1").status(), guarded + " must need the key");
        }
        for (String open : new String[]{"/", "/index.html", "/chatter", "/labs", "/lab", "/actuator/health", "/anything"}) {
            assertEquals(200, call(f, open, null, "1.1.1.1").status(), open + " is not guarded in this mode");
        }
    }

    @Test
    void aKeyIsRequiredOnlyWhenConfiguredAndMustMatchExactly() throws Exception {
        assertEquals(200, call(new LabAccessFilter("", 0), "/summarize", null, "1.1.1.1").status());
        var f = new LabAccessFilter("secret-key", 0);
        assertEquals(401, call(f, "/summarize", null, "1.1.1.1").status());
        assertEquals(401, call(f, "/summarize", "secret-kez", "1.1.1.1").status());
        assertEquals(401, call(f, "/summarize", "secret-key ", "1.1.1.1").status());
        assertEquals(200, call(f, "/summarize", "secret-key", "1.1.1.1").status());
    }

    @Test
    void theRefusalNeverEchoesTheConfiguredOrSubmittedKey() throws Exception {
        var r = call(new LabAccessFilter("secret-key", 0), "/summarize", "guess-123", "1.1.1.1");
        assertEquals("application/json", r.contentType().split(";")[0]);
        assertFalse(r.body().contains("secret-key"));
        assertFalse(r.body().contains("guess-123"));
        assertFalse(r.reachedController());
    }

    @Test
    void theRateLimitAnswers429WithRetryAfterAndIsPerClient() throws Exception {
        var f = new LabAccessFilter("", 3);
        for (int i = 0; i < 3; i++) assertEquals(200, call(f, "/summarize", null, "9.9.9.9").status());
        var refused = call(f, "/summarize", null, "9.9.9.9");
        assertEquals(429, refused.status());
        assertNotNull(refused.retryAfter());
        assertEquals(true, Integer.parseInt(refused.retryAfter()) >= 1);
        assertFalse(refused.reachedController(), "a refused request must not reach the model");
        assertEquals(200, call(f, "/summarize", null, "8.8.8.8").status(), "another client is unaffected");
    }

    @Test
    void zeroTurnsTheRateLimitOff() throws Exception {
        var f = new LabAccessFilter("", 0);
        for (int i = 0; i < 200; i++) assertEquals(200, call(f, "/summarize", null, "1.1.1.1").status());
        assertNull(call(f, "/summarize", null, "1.1.1.1").retryAfter());
    }

    @Test
    void fromEnvironmentReadsTheLabSecurityProperties() throws Exception {
        var env = new MockEnvironment().withProperty("lab.security.api-key", "k-1").withProperty("lab.security.rate-limit-per-minute", "0")
                .withProperty("lab.security.guarded-paths", "/chat, /lab/").withProperty("lab.security.open-get-paths", "/engine");
        var f = LabAccessFilter.fromEnvironment(env);
        assertEquals(401, call(f, "/chat/stream", null, "1.1.1.1").status());
        assertEquals(200, call(f, "/summarize", null, "1.1.1.1").status());
        var defaults = LabAccessFilter.fromEnvironment(new MockEnvironment());
        assertEquals(200, call(defaults, "/summarize", null, "1.1.1.1").status(), "no key configured means no key needed");
    }
}
