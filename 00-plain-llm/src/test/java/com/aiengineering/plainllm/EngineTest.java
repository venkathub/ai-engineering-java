package com.aiengineering.plainllm;

import com.aiengineering.plainllm.engine.EngineRouter;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The engine switch, the router and the spans. No Spring. */
class EngineTest {
    interface Greeter {
        String greet(String name);
        int fail();
    }

    @Test
    void theSwitchStartsOnTheConfiguredEngineAndChangesAtRuntime() {
        var sw = new EngineSwitch(EngineSwitch.ALL, " Plain ");
        assertThat(sw.current()).isEqualTo("plain");
        sw.select("SDK");
        assertThat(sw.current()).isEqualTo("sdk");
        assertThatThrownBy(() -> sw.select("gpt")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("[springai, plain, sdk]");
        assertThat(sw.current()).as("a refused change keeps the old engine").isEqualTo("sdk");
        assertThat(new EngineSwitch(EngineSwitch.ALL, null).current()).isEqualTo("springai");
        assertThat(new EngineSwitch(List.of("plain"), "").current()).isEqualTo("plain");
        assertThatThrownBy(() -> new EngineSwitch(List.of("plain"), "sdk")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theRouterForwardsEachCallToTheEngineSelectedAtThatMoment() {
        var sw = new EngineSwitch(EngineSwitch.ALL, "plain");
        Greeter plain = new Greeter() { public String greet(String n) { return "plain:" + n; } public int fail() { throw new IllegalStateException("plain boom"); } };
        Greeter sdk = new Greeter() { public String greet(String n) { return "sdk:" + n; } public int fail() { return 1; } };
        Greeter router = EngineRouter.route(Greeter.class, sw, Map.of("plain", plain, "sdk", sdk));
        assertThat(router.greet("a")).isEqualTo("plain:a");
        sw.select("sdk");
        assertThat(router.greet("a")).isEqualTo("sdk:a");
        assertThat(router.fail()).isEqualTo(1);
        sw.select("plain");
        assertThatThrownBy(router::fail).as("the adapter's own exception, not a reflection wrapper").isExactlyInstanceOf(IllegalStateException.class).hasMessage("plain boom");
        sw.select("springai");
        assertThatThrownBy(() -> router.greet("x")).isInstanceOf(IllegalStateException.class).hasMessageContaining("springai");
        assertThat(router.toString()).isEqualTo("EngineRouter[Greeter -> springai]");
        assertThat(router).isEqualTo(router);
    }

    @Test
    void anObserverSeesEveryRoutedCallWithItsEngineAndStaysOutOfTheWayOtherwise() {
        var sw = new EngineSwitch(EngineSwitch.ALL, "plain");
        Greeter router = EngineRouter.route(Greeter.class, sw, Map.of(
                "plain", new Greeter() { public String greet(String n) { return "plain:" + n; } public int fail() { return 0; } },
                "sdk", new Greeter() { public String greet(String n) { return "sdk:" + n; } public int fail() { return 0; } }));
        List<String> seen = new ArrayList<>();
        EngineRouter.observeWith((type, call, returnType, next) -> { seen.add(call + " returns " + returnType.getSimpleName()); return next.run(); });
        try {
            assertThat(router.greet("a")).isEqualTo("plain:a");   // same answer with an observer
            sw.select("sdk");
            router.greet("b");
            assertThat(seen).containsExactly("Greeter.greet(String) -> plain returns String", "Greeter.greet(String) -> sdk returns String");
        } finally {
            EngineRouter.observeWith(null);
        }
        router.greet("c");
        assertThat(seen).hasSize(2);   // removed: nothing more is reported
    }

    @Test
    void eachEngineStampsItsOwnModelSpansAndNotTheHttpStep() {
        var registry = ObservationRegistry.create();
        var seen = new ArrayList<Map<String, String>>();
        registry.observationConfig().observationHandler(new io.micrometer.observation.ObservationHandler<Observation.Context>() {
            @Override public boolean supportsContext(Observation.Context c) { return true; }
            @Override public void onStop(Observation.Context c) {
                var m = new java.util.HashMap<String, String>();
                c.getAllKeyValues().forEach(kv -> m.put(kv.getKey(), kv.getValue()));
                seen.add(m);
            }
        });
        Spans.model(registry, "sdk", "m", 10, null).stop();
        Spans.http(registry, "h", "POST", "/x").stop();
        assertThat(seen).hasSize(2);
        assertThat(seen.get(0)).containsEntry("app.llm.engine", "sdk");
        assertThat(seen.get(1)).doesNotContainKey("app.llm.engine");
    }

    @Test
    void aCallProducesAModelSpanWithAnHttpChildThatEndsWhenHeadersArrive() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            ex.getRequestBody().readAllBytes();
            byte[] b = "{\"content\":[{\"type\":\"text\",\"text\":\"ok\"}],\"usage\":{\"input_tokens\":4,\"output_tokens\":2},\"stop_reason\":\"end_turn\"}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
        var registry = ObservationRegistry.create();
        var names = new ArrayList<String>();
        var attrs = new ArrayList<Map<String, String>>();
        var parents = new ArrayList<String>();
        registry.observationConfig().observationHandler(new io.micrometer.observation.ObservationHandler<Observation.Context>() {
            @Override public boolean supportsContext(Observation.Context c) { return true; }
            @Override public void onStop(Observation.Context c) {
                names.add(c.getName());
                parents.add(c.getParentObservation() == null ? "-" : c.getParentObservation().getContextView().getName());
                var m = new java.util.HashMap<String, String>();
                c.getAllKeyValues().forEach(kv -> m.put(kv.getKey(), kv.getValue()));
                attrs.add(m);
            }
        });
        try {
            new AnthropicMessages("k", "claude-test", "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, registry)
                    .send(MessagesRequest.of(null, "hi", 10));
        } finally {
            server.stop(0);
        }
        assertThat(names).containsExactly("http.client.requests", "gen_ai.client.operation");
        assertThat(parents).containsExactly("gen_ai.client.operation", "-");
        assertThat(attrs.get(0)).containsEntry("status", "200").containsEntry("uri", "/v1/messages").containsEntry("client.name", "127.0.0.1");
        assertThat(attrs.get(1)).containsEntry("app.llm.engine", "plain").containsEntry("gen_ai.usage.input_tokens", "4").containsEntry("gen_ai.usage.output_tokens", "2");
    }

    @Test
    void theModelSpanReportsTheTotalPromptAndTheCachePartsLikeSpringAiDoes() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            ex.getRequestBody().readAllBytes();
            byte[] b = ("{\"content\":[{\"type\":\"text\",\"text\":\"ok\"}],\"usage\":{\"input_tokens\":4,\"output_tokens\":2,"
                    + "\"cache_read_input_tokens\":2600,\"cache_creation_input_tokens\":11},\"stop_reason\":\"end_turn\"}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.createContext("/v1/chat/completions", ex -> {
            ex.getRequestBody().readAllBytes();
            byte[] b = ("{\"choices\":[{\"message\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":1763,\"completion_tokens\":3,"
                    + "\"prompt_tokens_details\":{\"cached_tokens\":1664}}}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
        var registry = ObservationRegistry.create();
        var attrs = new ArrayList<Map<String, String>>();
        registry.observationConfig().observationHandler(new io.micrometer.observation.ObservationHandler<Observation.Context>() {
            @Override public boolean supportsContext(Observation.Context c) { return "gen_ai.client.operation".equals(c.getName()); }
            @Override public void onStop(Observation.Context c) {
                var m = new java.util.HashMap<String, String>();
                c.getAllKeyValues().forEach(kv -> m.put(kv.getKey(), kv.getValue()));
                attrs.add(m);
            }
        });
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        try {
            new AnthropicMessages("k", "claude-test", url, Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, registry).send(MessagesRequest.of(null, "hi", 10));
            new OpenAiChatCompletions("k", "gpt-test", url, Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, registry).chat(MessagesRequest.of(null, "hi", 10));
        } finally {
            server.stop(0);
        }
        // Anthropic reports 4 uncached + 2600 read + 11 written; the span shows the total (2615) and the parts, as Spring AI's span does
        assertThat(attrs.get(0)).containsEntry("gen_ai.usage.input_tokens", "2615").containsEntry("gen_ai.usage.cache_read.input_tokens", "2600")
                .containsEntry("gen_ai.usage.cache_creation.input_tokens", "11");
        // OpenAI's prompt_tokens already include the cached ones: total stays 1763, 1664 of them from the cache
        assertThat(attrs.get(1)).containsEntry("gen_ai.usage.input_tokens", "1763").containsEntry("gen_ai.usage.cache_read.input_tokens", "1664");
    }
}
