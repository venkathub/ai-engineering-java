package com.aiengineering.llm_fundamentals.api;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The money guard, tested without starting Spring. */
class LabAccessFilterTest {
    private record Result(int status, String body, String retryAfter, String contentType, boolean reachedController) {}

    private static Result call(LabAccessFilter f, String path, String key, String remote) throws Exception {
        var req = new MockHttpServletRequest("GET", path);
        req.setRemoteAddr(remote);
        if (key != null) req.addHeader("X-Lab-Key", key);
        var res = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        f.doFilter(req, res, chain);
        return new Result(res.getStatus(), res.getContentAsString(), res.getHeader("Retry-After"), res.getContentType(), chain.getRequest() != null);
    }

    @Test
    void onlyTheModelSpendingEndpointsAreGuarded() throws Exception {
        var f = new LabAccessFilter("secret-key", 1);
        for (String open : new String[]{"/", "/index.html", "/trace/abc", "/actuator/health", "/labkit/lab.js"}) {
            assertEquals(200, call(f, open, null, "1.1.1.1").status(), open + " must stay open");
        }
        assertEquals(401, call(f, "/chat", null, "1.1.1.1").status());
        assertEquals(401, call(f, "/chat/stream", null, "1.1.1.1").status());
        assertEquals(401, call(f, "/lab/providers", null, "1.1.1.1").status());
    }

    @Test
    void aKeyIsRequiredOnlyWhenConfiguredAndMustMatchExactly() throws Exception {
        var noKey = new LabAccessFilter("", 0);
        assertEquals(200, call(noKey, "/lab/model", null, "1.1.1.1").status());

        var f = new LabAccessFilter("secret-key", 0);
        assertEquals(401, call(f, "/lab/model", null, "1.1.1.1").status());
        assertEquals(401, call(f, "/lab/model", "secret-kez", "1.1.1.1").status());
        assertEquals(401, call(f, "/lab/model", "secret-key ", "1.1.1.1").status());
        assertEquals(200, call(f, "/lab/model", "secret-key", "1.1.1.1").status());
    }

    @Test
    void theRefusalNeverEchoesTheConfiguredOrSubmittedKey() throws Exception {
        var r = call(new LabAccessFilter("secret-key", 0), "/lab/model", "guess-123", "1.1.1.1");
        assertEquals("application/json", r.contentType().split(";")[0]);
        assertFalse(r.body().contains("secret-key"));
        assertFalse(r.body().contains("guess-123"));
        assertFalse(r.reachedController());
    }

    @Test
    void theRateLimitAnswers429WithRetryAfterAndIsPerClient() throws Exception {
        var f = new LabAccessFilter("", 3);
        for (int i = 0; i < 3; i++) assertEquals(200, call(f, "/lab/model", null, "9.9.9.9").status());
        var refused = call(f, "/lab/model", null, "9.9.9.9");
        assertEquals(429, refused.status());
        assertNotNull(refused.retryAfter());
        assertEquals(true, Integer.parseInt(refused.retryAfter()) >= 1);
        assertFalse(refused.reachedController(), "a refused request must not reach the model");
        assertEquals(200, call(f, "/lab/model", null, "8.8.8.8").status(), "another client is unaffected");
    }

    @Test
    void zeroTurnsTheRateLimitOff() throws Exception {
        var f = new LabAccessFilter("", 0);
        for (int i = 0; i < 200; i++) assertEquals(200, call(f, "/lab/model", null, "1.1.1.1").status());
        assertNull(call(f, "/lab/model", null, "1.1.1.1").retryAfter());
    }
}
