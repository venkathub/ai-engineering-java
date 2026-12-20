package com.aiengineering.chat_memory.api;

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
    void conversationsAreGuardedForReadingWritingAndDeletingBecauseTheyHoldWhatUsersSaid() throws Exception {
        var f = filterWithKey();
        assertEquals(401, status(f, "POST", "/conversations/demo-1/messages"));
        assertEquals(401, status(f, "POST", "/conversations/demo-1/messages/stream"));
        assertEquals(401, status(f, "POST", "/conversations/demo-1/preview"));
        assertEquals(401, status(f, "POST", "/conversations/demo-1/compare"));
        assertEquals(401, status(f, "GET", "/conversations/demo-1/messages"), "stored chats are private even though reading them costs no tokens");
        assertEquals(401, status(f, "DELETE", "/conversations/demo-1"));
        assertEquals(401, status(f, "GET", "/conversations"));
        assertEquals(401, status(f, "GET", "/memory"));
    }

    @Test
    void aConversationIdThatLooksLikeAStaticFileIsStillGuarded() throws Exception {
        var f = filterWithKey();
        // A conversation id may contain a dot (ConversationKey allows letters, digits and . _ -), so "x.js" is a valid id, not a file.
        assertEquals(401, status(f, "DELETE", "/conversations/x.js"));
        assertEquals(401, status(f, "GET", "/conversations/x.js/messages"));
        assertEquals(401, status(f, "POST", "/conversations/x.html/messages"));
        assertEquals(401, status(f, "DELETE", "/conversations/notes.css"));
        // Spring MVC drops ";path-parameters" before it picks a controller, so these reach GET /memory and GET /conversations.
        assertEquals(401, status(f, "GET", "/memory;.js"));
        assertEquals(401, status(f, "GET", "/conversations;x=.js"));
    }

    @Test
    void theEngineReadThePageAndTheToolingStayOpen() throws Exception {
        var f = filterWithKey();
        assertEquals(200, status(f, "GET", "/engine"));
        assertEquals(401, status(f, "POST", "/engine"), "switching the engine is guarded");
        for (String p : new String[]{"/", "/index.html", "/labkit/lab.js", "/labkit/lab.css", "/llmkit/engine-picker.js", "/llmkit/provider-picker.js", "/trace/abc", "/actuator/health"}) assertEquals(200, status(f, "GET", p), p);
    }
}
