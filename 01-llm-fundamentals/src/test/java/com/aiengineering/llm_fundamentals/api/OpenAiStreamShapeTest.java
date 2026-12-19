package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.llm.chat.OpenAiChat;
import com.aiengineering.llm.plain.PlainOpenAiChat;
import com.aiengineering.llm.sdk.SdkOpenAiChat;
import com.aiengineering.llm.springai.SpringAiOpenAiChat;
import com.aiengineering.llm_fundamentals.infrastructure.openai.OpenAiChatProvider;
import com.aiengineering.plainllm.OpenAiChatCompletions;
import com.aiengineering.sdkllm.OpenAiSdk;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.codec.ServerSentEvent;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The shape of module 01's OpenAI stream, end to end through every engine: a fake OpenAI server sends a real-looking chat-completions stream
 * (role chunk, text deltas, a finish chunk, a usage-only chunk with NO choices, then {@code [DONE]}), the OpenAI provider streams it, and each
 * chunk goes through the controller's own mapping to a server-sent event. What a browser or Bruno sees must be identical on Spring AI, plain Java
 * and the official SDK: unnamed events carrying the text pieces, then ONE {@code usage} event {"in":..,"out":..}, nothing else.
 */
class OpenAiStreamShapeTest {
    static final JsonMapper JSON = new JsonMapper();

    HttpServer server;
    final List<String> bodies = new ArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", this::answer);   // the OpenAI clients differ on whether the base URL already carries /v1
        server.createContext("/chat/completions", this::answer);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void answer(HttpExchange ex) throws IOException {
        bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        ex.getResponseHeaders().add("content-type", "text/event-stream");
        String out = chunk("{\"role\":\"assistant\",\"content\":\"\"}", null)
                + chunk("{\"content\":\"1\"}", null)
                + chunk("{\"content\":\", \"}", null)
                + chunk("{\"content\":\"2\"}", null)
                + chunk("{\"content\":\", 3\"}", null)
                + chunk("{}", "stop")
                + "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"gpt-test\",\"choices\":[],"
                + "\"usage\":{\"prompt_tokens\":14,\"completion_tokens\":8,\"total_tokens\":22}}\n\n"
                + "data: [DONE]\n\n";
        byte[] b = out.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(200, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    private static String chunk(String delta, String finish) {
        return "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,\"delta\":" + delta
                + ",\"finish_reason\":" + (finish == null ? "null" : "\"" + finish + "\"") + "}]}\n\n";
    }

    private Map<String, OpenAiChat> engines() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        Map<String, OpenAiChat> m = new LinkedHashMap<>();
        m.put("springai", new SpringAiOpenAiChat("k", "gpt-test", url, 5000, 1, ObservationRegistry.NOOP));
        m.put("plain", new PlainOpenAiChat(new OpenAiChatCompletions("k", "gpt-test", url, Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, null)));
        m.put("sdk", new SdkOpenAiChat(new OpenAiSdk("k", "gpt-test", url, Duration.ofSeconds(2), Duration.ofSeconds(5), 0, null)));
        return m;
    }

    private static List<ServerSentEvent<String>> events(OpenAiChat engine) {
        return new OpenAiChatProvider(engine, "gpt-test").stream("Count from 1 to 3").map(ChatController::toEvent).collectList().block(Duration.ofSeconds(10));
    }

    @Test
    void everyEngineProducesTheSameServerSentEvents() {
        engines().forEach((name, engine) -> {
            var events = events(engine);
            var text = events.stream().filter(e -> e.event() == null).toList();
            var named = events.stream().filter(e -> e.event() != null).toList();

            assertThat(text).as(name + ": text arrives in several pieces, not one lump").hasSizeGreaterThan(1);
            assertThat(text.stream().map(ServerSentEvent::data).reduce("", String::concat)).as(name + ": pieces join to the answer").isEqualTo("1, 2, 3");
            assertThat(text).as(name + ": the role-only and finish chunks carry no text, so they produce no event").noneMatch(e -> e.data() == null || e.data().isEmpty());

            assertThat(named).as(name + ": exactly one named event").hasSize(1);
            assertThat(named.get(0).event()).as(name).isEqualTo("usage");
            assertThat(named.get(0).data()).as(name + ": prompt and completion tokens from the usage-only chunk").isEqualTo("{\"in\":14,\"out\":8}");
            assertThat(events.get(events.size() - 1).event()).as(name + ": usage comes last").isEqualTo("usage");
            assertThat(events).as(name + ": module 01 sends no schema, so no stop event").noneMatch(e -> "stop".equals(e.event()));
        });
    }

    @Test
    void theRequestAsksForAStreamWithUsageAndSendsTheQuestionAsAUserMessage() {
        engines().forEach((name, engine) -> {
            events(engine);
            JsonNode body = JSON.readTree(bodies.get(bodies.size() - 1));
            assertThat(body.path("stream").asBoolean()).as(name).isTrue();
            assertThat(body.path("stream_options").path("include_usage").asBoolean()).as(name + ": without this OpenAI sends no token counts").isTrue();
            assertThat(body.path("model").asString()).as(name).isEqualTo("gpt-test");
            assertThat(body.path("messages").path(0).path("role").asString()).as(name).isEqualTo("user");
            assertThat(body.path("messages").path(0).path("content").asString()).as(name).isEqualTo("Count from 1 to 3");
            assertThat(body.has("response_format")).as(name + ": no schema in module 01").isFalse();
        });
    }
}
