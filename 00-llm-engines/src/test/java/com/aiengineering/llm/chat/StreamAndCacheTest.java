package com.aiengineering.llm.chat;

import com.aiengineering.llm.plain.PlainLlmChat;
import com.aiengineering.llm.sdk.SdkLlmChat;
import com.aiengineering.llm.springai.SpringAiLlmChat;
import com.aiengineering.plainllm.AnthropicMessages;
import com.aiengineering.sdkllm.AnthropicSdk;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Streamed structured output and prompt caching on all three engines, against a fake Anthropic server that records each request and answers either
 * with a JSON message (with cache counters) or with a server-sent-event stream. No key, no network.
 */
class StreamAndCacheTest {
    static final String SCHEMA = "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\"}},\"required\":[\"label\"],\"additionalProperties\":false}";
    static final JsonMapper JSON = new JsonMapper();

    HttpServer server;
    final List<String> bodies = new ArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body);
            boolean stream = JSON.readTree(body).path("stream").asBoolean(false);
            String out;
            if (stream) {
                ex.getResponseHeaders().add("content-type", "text/event-stream");
                out = "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"id\":\"m\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-test\","
                        + "\"content\":[],\"stop_reason\":null,\"stop_sequence\":null,\"usage\":{\"input_tokens\":9,\"output_tokens\":1}}}\n\n"
                        + "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}\n\n"
                        + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"{\\\"label\\\":\"}}\n\n"
                        + "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"\\\"BILLING\\\"}\"}}\n\n"
                        + "event: content_block_stop\ndata: {\"type\":\"content_block_stop\",\"index\":0}\n\n"
                        + "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\",\"stop_sequence\":null},\"usage\":{\"output_tokens\":4}}\n\n"
                        + "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n";
            } else {
                ex.getResponseHeaders().add("content-type", "application/json");
                out = "{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-test\",\"content\":[{\"type\":\"text\",\"text\":\"ok\"}],"
                        + "\"stop_reason\":\"end_turn\",\"stop_sequence\":null,\"usage\":{\"input_tokens\":12,\"output_tokens\":2,"
                        + "\"cache_read_input_tokens\":1500,\"cache_creation_input_tokens\":300}}";
            }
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

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private List<LlmChat> engines() {
        var plain = new PlainLlmChat(new AnthropicMessages("k", "claude-test", url(), Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, null), 256);
        var sdk = new SdkLlmChat(new AnthropicSdk("k", "claude-test", url(), Duration.ofSeconds(2), Duration.ofSeconds(5), 0, null), 256);
        var model = AnthropicChatModel.builder().options(AnthropicChatOptions.builder().apiKey("k").baseUrl(url()).model("claude-test").maxTokens(256).build()).build();
        return List.of(plain, sdk, new SpringAiLlmChat(ChatClient.builder(model), model));
    }

    private JsonNode last() {
        return JSON.readTree(bodies.get(bodies.size() - 1));
    }

    @Test
    void everyEngineStreamsTheSchemaAndReportsTheStopReason() {
        for (LlmChat engine : engines()) {
            List<StreamChunk> chunks = engine.stream(ChatRequest.ofUser("classify", "charged twice").withSchema(SCHEMA)).collectList().block(Duration.ofSeconds(10));
            String name = engine.activeProvider();
            JsonNode body = last();
            assertThat(body.path("stream").asBoolean()).as(name).isTrue();
            assertThat(body.path("output_config").path("format").path("type").asString()).as(name).isEqualTo("json_schema");
            String text = chunks.stream().filter(c -> c instanceof StreamChunk.Text).map(c -> ((StreamChunk.Text) c).text()).reduce("", String::concat);
            assertThat(text).as(name).isEqualTo("{\"label\":\"BILLING\"}");
            assertThat(chunks.stream().filter(c -> c instanceof StreamChunk.Text)).as(name + " streams in more than one piece").hasSizeGreaterThan(1);
            assertThat(chunks).as(name).anySatisfy(c -> assertThat(c).isInstanceOfSatisfying(StreamChunk.Stop.class, s -> assertThat(s.reason()).isEqualToIgnoringCase("end_turn")));
        }
    }

    @Test
    void aStreamWithoutASchemaStaysAsBeforeWithNoStopChunk() {
        for (LlmChat engine : engines()) {
            List<StreamChunk> chunks = engine.stream("system", "hi").collectList().block(Duration.ofSeconds(10));
            assertThat(chunks).as(engine.activeProvider()).noneMatch(c -> c instanceof StreamChunk.Stop);
            assertThat(last().has("output_config")).as(engine.activeProvider()).isFalse();
        }
    }

    @Test
    void cachingAsksForCacheControlAndReportsTheCacheCounters() {
        for (LlmChat engine : engines()) {
            var out = engine.complete(new ChatRequest("long policy", List.of(new Msg("user", "q")), null).withCache());
            String name = engine.activeProvider();
            // plain and sdk send the top-level cache_control; Spring AI puts the breakpoint on the system block: either way the request asks for caching
            assertThat(last().toString()).as(name).contains("\"cache_control\"").contains("ephemeral");
            assertThat(out.inputTokens()).as(name + ": input tokens mean the UNCACHED part on every engine").isEqualTo(12L);
            assertThat(out.cacheReadTokens()).as(name).isEqualTo(1500L);
            assertThat(out.cacheWriteTokens()).as(name).isEqualTo(300L);
        }
    }

    @Test
    void withoutTheFlagNoEngineSendsCacheControl() {
        for (LlmChat engine : engines()) {
            engine.complete(new ChatRequest("long policy", List.of(new Msg("user", "q")), null));
            assertThat(last().toString()).as(engine.activeProvider()).doesNotContain("cache_control");
        }
    }
}
