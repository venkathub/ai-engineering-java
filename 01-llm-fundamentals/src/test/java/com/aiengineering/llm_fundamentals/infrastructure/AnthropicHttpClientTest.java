package com.aiengineering.llm_fundamentals.infrastructure;

import com.aiengineering.llm_fundamentals.domain.model.Completion;
import com.aiengineering.llm_fundamentals.domain.model.ProbeResult;
import com.aiengineering.llm_fundamentals.infrastructure.anthropic.AnthropicHttpClient;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The adapter against a fake Anthropic server on localhost: no API key, no network, no cost.
 * It proves the parts that only fail in production: timeouts, retries, error mapping, key handling and tracing.
 */
class AnthropicHttpClientTest {
    private static final String KEY = "fake-key-for-tests-only";

    record Seen(String method, String path, String body, String apiKey, String version) {}

    /** One scripted reply. */
    record Reply(int status, String json, long delayMs) {
        Reply(int status, String json) { this(status, json, 0); }
    }

    private HttpServer server;
    private final List<Seen> seen = new CopyOnWriteArrayList<>();
    private final Deque<Reply> script = new ArrayDeque<>();
    private Reply fallback = new Reply(200, "{}");

    @BeforeEach
    void startFakeApi() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            seen.add(new Seen(ex.getRequestMethod(), ex.getRequestURI().getPath(), body, ex.getRequestHeaders().getFirst("x-api-key"), ex.getRequestHeaders().getFirst("anthropic-version")));
            Reply r;
            synchronized (script) { r = script.isEmpty() ? fallback : script.poll(); }
            try { Thread.sleep(r.delayMs()); } catch (InterruptedException ignore) { /* test only */ }
            byte[] out = r.json().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", "application/json");
            ex.sendResponseHeaders(r.status(), out.length);
            try (var os = ex.getResponseBody()) { os.write(out); } catch (IOException ignore) { /* client timed out */ }
        });
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());   // the default is ONE thread: a slow reply would block the retry
        server.start();
    }

    @AfterEach
    void stopFakeApi() { server.stop(0); }

    private AnthropicHttpClient client(int maxAttempts, int readTimeoutMs, ObservationRegistry registry) {
        return new AnthropicHttpClient(KEY, "claude-test", 4096, "http://127.0.0.1:" + server.getAddress().getPort(),
                1000, readTimeoutMs, maxAttempts, 1, RestClient.builder(), registry);
    }

    private static final String OK = "{\"content\":[{\"type\":\"text\",\"text\":\"Robo\"},{\"type\":\"text\",\"text\":\"Brews\"}],"
            + "\"usage\":{\"input_tokens\":12,\"output_tokens\":4},\"stop_reason\":\"end_turn\"}";

    @Test
    void sampleSendsKeyVersionAndSamplingAndParsesTheReply() {
        script.add(new Reply(200, OK));
        Completion c = client(3, 2000, ObservationRegistry.NOOP).sample("claude-sonnet-4-6", "name a cafe", 0.0, null, 64);
        assertEquals("RoboBrews", c.answer());
        assertEquals(12L, c.inputTokens());
        assertEquals(4L, c.outputTokens());
        assertEquals("end_turn", c.stopReason());
        Seen s = seen.get(0);
        assertEquals("/v1/messages", s.path());
        assertEquals(KEY, s.apiKey());
        assertEquals("2023-06-01", s.version());
        assertTrue(s.body().contains("\"temperature\":0.0"), s.body());
        assertTrue(s.body().contains("claude-sonnet-4-6"));
        assertFalse(s.body().contains("top_p"), "top_p must not be sent when not asked for");
    }

    @Test
    void aProviderRefusalIsNotRetriedAndItsTextIsRedacted() {
        script.add(new Reply(400, "{\"error\":{\"type\":\"invalid_request_error\",\"message\":\"temperature is deprecated; key sk-ant-leaked-9999\"}}"));
        var ex = assertThrows(IllegalStateException.class, () -> client(3, 2000, ObservationRegistry.NOOP).sample("claude-sonnet-5-5", "x", 0.5, null, 8));
        assertTrue(ex.getMessage().contains("temperature is deprecated"), ex.getMessage());
        assertFalse(ex.getMessage().contains("sk-ant-leaked-9999"), "a key echoed by the provider must be masked");
        assertEquals(1, seen.size(), "a 4xx is a real answer: retrying cannot help and would cost money");
    }

    @Test
    void overloadedAndRateLimitedAnswersAreRetriedUntilSuccess() {
        script.add(new Reply(529, "{\"error\":{\"message\":\"Overloaded\"}}"));
        script.add(new Reply(429, "{\"error\":{\"message\":\"slow down\"}}"));
        script.add(new Reply(200, OK));
        Completion c = client(3, 2000, ObservationRegistry.NOOP).sample("m", "x", null, null, 8);
        assertEquals("RoboBrews", c.answer());
        assertEquals(3, seen.size());
    }

    @Test
    void retriesStopAtMaxAttemptsAndThenReportTheLastError() {
        fallback = new Reply(503, "{\"error\":{\"message\":\"unavailable\"}}");
        var ex = assertThrows(IllegalStateException.class, () -> client(3, 2000, ObservationRegistry.NOOP).sample("m", "x", null, null, 8));
        assertTrue(ex.getMessage().contains("unavailable"));
        assertEquals(3, seen.size());
    }

    @Test
    void aSlowServerIsGivenUpOnInsteadOfHangingForever() {
        script.add(new Reply(200, OK, 1500));
        long t0 = System.nanoTime();
        var ex = assertThrows(IllegalStateException.class, () -> client(1, 300, ObservationRegistry.NOOP).sample("m", "x", null, null, 8));
        assertTrue(ex.getMessage().contains("did not answer"), "a plain-words message, not a Java type error: " + ex.getMessage());
        assertFalse(ex.getMessage().contains("java.util"), ex.getMessage());
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertTrue(ms < 1400, "the read timeout (300 ms) must cut the call short, took " + ms + " ms");
    }

    @Test
    void aTimeoutIsRetriedLikeAnyOtherNetworkFailure() {
        script.add(new Reply(200, OK, 1200));
        script.add(new Reply(200, OK));
        Completion c = client(2, 300, ObservationRegistry.NOOP).sample("m", "x", null, null, 8);
        assertEquals("RoboBrews", c.answer());
        assertEquals(2, seen.size(), "the first attempt timed out, the second succeeded");
    }

    @Test
    void aDirectCallShowsUpInTheTraceAsAModelSpanWithTokens() {
        var stopped = new ArrayList<Observation.Context>();
        var registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new ObservationHandler<Observation.Context>() {
            @Override public boolean supportsContext(Observation.Context c) { return true; }
            @Override public void onStop(Observation.Context c) { stopped.add(c); }
        });
        script.add(new Reply(200, OK));
        client(1, 2000, registry).sample("claude-sonnet-4-6", "x", 1.0, null, 8);
        assertEquals(1, stopped.size());
        Observation.Context c = stopped.get(0);
        assertEquals("gen_ai.client.operation", c.getName());
        assertEquals("anthropic", c.getLowCardinalityKeyValue("gen_ai.system").getValue());
        assertEquals("claude-sonnet-4-6", c.getLowCardinalityKeyValue("gen_ai.request.model").getValue());
        assertEquals("12", c.getHighCardinalityKeyValue("gen_ai.usage.input_tokens").getValue());
        assertEquals("4", c.getHighCardinalityKeyValue("gen_ai.usage.output_tokens").getValue());
        assertEquals("1.0", c.getHighCardinalityKeyValue("gen_ai.request.temperature").getValue());
    }

    @Test
    void aFailedDirectCallIsRecordedOnTheSpanToo() {
        var errors = new ArrayList<Throwable>();
        var registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new ObservationHandler<Observation.Context>() {
            @Override public boolean supportsContext(Observation.Context c) { return true; }
            @Override public void onError(Observation.Context c) { errors.add(c.getError()); }
        });
        script.add(new Reply(400, "{\"error\":{\"message\":\"nope\"}}"));
        assertThrows(IllegalStateException.class, () -> client(1, 2000, registry).sample("m", "x", 0.5, null, 8));
        assertEquals(1, errors.size());
    }

    @Test
    void probeReportsEachParameterAsAcceptedOrRejected() {
        script.add(new Reply(400, "{\"error\":{\"message\":\"`temperature` is deprecated for this model.\"}}"));
        script.add(new Reply(200, "{\"content\":[],\"usage\":{}}"));
        script.add(new Reply(400, "{\"error\":{\"message\":\"top_k is deprecated\"}}"));
        List<ProbeResult> r = client(1, 2000, ObservationRegistry.NOOP).probe("m");
        assertEquals(List.of("temperature", "top_p", "top_k"), r.stream().map(ProbeResult::param).toList());
        assertEquals(List.of(false, true, false), r.stream().map(ProbeResult::accepted).toList());
        assertTrue(r.get(0).message().contains("deprecated"));
        assertTrue(seen.stream().allMatch(s -> s.body().contains("\"max_tokens\":1")), "probes must stay tiny");
    }

    @Test
    void modelInfoIsParsedAndCachedAndFailuresDoNotThrow() {
        script.add(new Reply(200, "{\"display_name\":\"Test Model\",\"max_input_tokens\":1000000,\"max_tokens\":128000}"));
        var c = client(1, 2000, ObservationRegistry.NOOP);
        var info = c.info();
        assertEquals("Test Model", info.displayName());
        assertEquals(1_000_000L, info.maxInputTokens());
        assertEquals(128_000L, info.maxOutputTokens());
        c.info();
        assertEquals(1, seen.size(), "the second call must come from the cache");

        var failing = client(1, 2000, ObservationRegistry.NOOP);
        fallback = new Reply(401, "{\"error\":{\"message\":\"invalid x-api-key\"}}");
        assertEquals("invalid x-api-key", failing.info().error());
    }

    @Test
    void countReturnsTheProvidersNumber() {
        script.add(new Reply(200, "{\"input_tokens\":19}"));
        assertEquals(19L, client(1, 2000, ObservationRegistry.NOOP).count("be brief", "hello"));
        assertEquals("/v1/messages/count_tokens", seen.get(0).path());
        assertTrue(seen.get(0).body().contains("be brief"));
    }
}
