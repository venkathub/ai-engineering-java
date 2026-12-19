package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.plain.PlainLlmChat;
import com.aiengineering.llm.sdk.SdkLlmChat;
import com.aiengineering.llm.springai.SpringAiLlmChat;
import com.aiengineering.llm_fundamentals.infrastructure.anthropic.AnthropicChatProvider;
import com.aiengineering.plainllm.AnthropicMessages;
import com.aiengineering.sdkllm.AnthropicSdk;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.codec.ServerSentEvent;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The shape of module 01's Claude stream, end to end through every engine: a fake Anthropic server sends a real-looking Messages stream
 * (message_start with the input tokens, content_block_start, text deltas, content_block_stop, message_delta with the output tokens, message_stop),
 * the Anthropic provider streams it, and each chunk goes through the controller's own mapping to a server-sent event. A browser or Bruno must see the
 * same thing on Spring AI, plain Java and the official SDK as on the OpenAI side: unnamed events carrying the text pieces, then ONE
 * {@code usage} event {"in":..,"out":..}, nothing else.
 */
class AnthropicStreamShapeTest {
    static final JsonMapper JSON = new JsonMapper();

    HttpServer server;
    final List<String> bodies = new ArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            ex.getResponseHeaders().add("content-type", "text/event-stream");
            String out = "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"id\":\"m\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-test\","
                    + "\"content\":[],\"stop_reason\":null,\"stop_sequence\":null,\"usage\":{\"input_tokens\":14,\"output_tokens\":1}}}\n\n"
                    + "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}\n\n"
                    + delta("1") + delta(", ") + delta("2") + delta(", 3")
                    + "event: content_block_stop\ndata: {\"type\":\"content_block_stop\",\"index\":0}\n\n"
                    + "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\",\"stop_sequence\":null},\"usage\":{\"output_tokens\":8}}\n\n"
                    + "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n";
            byte[] b = out.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static String delta(String text) {
        return "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"" + text + "\"}}\n\n";
    }

    private Map<String, LlmChat> engines() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        var model = AnthropicChatModel.builder().options(AnthropicChatOptions.builder().apiKey("k").baseUrl(url).model("claude-test").maxTokens(256).build()).build();
        Map<String, LlmChat> m = new LinkedHashMap<>();
        m.put("springai", new SpringAiLlmChat(ChatClient.builder(model), model));
        m.put("plain", new PlainLlmChat(new AnthropicMessages("k", "claude-test", url, Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, null), 256));
        m.put("sdk", new SdkLlmChat(new AnthropicSdk("k", "claude-test", url, Duration.ofSeconds(2), Duration.ofSeconds(5), 0, null), 256));
        return m;
    }

    private static List<ServerSentEvent<String>> events(LlmChat engine) {
        return new AnthropicChatProvider(engine, "claude-test").stream("Count from 1 to 3").map(ChatController::toEvent).collectList().block(Duration.ofSeconds(10));
    }

    @Test
    void everyEngineProducesTheSameServerSentEvents() {
        engines().forEach((name, engine) -> {
            var events = events(engine);
            var text = events.stream().filter(e -> e.event() == null).toList();
            var named = events.stream().filter(e -> e.event() != null).toList();

            assertThat(text).as(name + ": text arrives in several pieces, not one lump").hasSizeGreaterThan(1);
            assertThat(text.stream().map(ServerSentEvent::data).reduce("", String::concat)).as(name + ": pieces join to the answer").isEqualTo("1, 2, 3");
            assertThat(text).as(name + ": empty deltas produce no event").noneMatch(e -> e.data() == null || e.data().isEmpty());

            assertThat(named).as(name + ": exactly one named event").hasSize(1);
            assertThat(named.get(0).event()).as(name).isEqualTo("usage");
            assertThat(named.get(0).data()).as(name + ": input tokens from message_start, output tokens from message_delta").isEqualTo("{\"in\":14,\"out\":8}");
            assertThat(events.get(events.size() - 1).event()).as(name + ": usage comes last").isEqualTo("usage");
            assertThat(events).as(name + ": module 01 sends no schema, so no stop event").noneMatch(e -> "stop".equals(e.event()));
        });
    }

    @Test
    void theRequestAsksForAStreamAndSendsTheQuestionAsAUserMessageWithoutASchema() {
        engines().forEach((name, engine) -> {
            events(engine);
            JsonNode body = JSON.readTree(bodies.get(bodies.size() - 1));
            assertThat(body.path("stream").asBoolean()).as(name).isTrue();
            assertThat(body.path("model").asString()).as(name).isEqualTo("claude-test");
            assertThat(body.path("messages").path(0).path("role").asString()).as(name).isEqualTo("user");
            assertThat(body.path("messages").path(0).path("content").toString()).as(name).contains("Count from 1 to 3");
            assertThat(body.has("output_config")).as(name + ": no schema in module 01").isFalse();
        });
    }
}
