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
 * Provider-NATIVE structured output on all three engines: each one must put the schema in {@code output_config.format} (type json_schema), and none
 * may do so when no schema is asked for. A fake Anthropic server records the exact request each engine sends: no key, no network.
 */
class NativeStructuredOutputTest {
    static final String SCHEMA = "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"enum\":[\"BILLING\",\"OTHER\"]}},"
            + "\"required\":[\"label\"],\"additionalProperties\":false}";
    static final JsonMapper JSON = new JsonMapper();

    HttpServer server;
    final List<String> bodies = new ArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] b = ("{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-test\","
                    + "\"content\":[{\"type\":\"text\",\"text\":\"{\\\"label\\\":\\\"BILLING\\\"}\"}],\"stop_reason\":\"end_turn\",\"stop_sequence\":null,"
                    + "\"usage\":{\"input_tokens\":9,\"output_tokens\":4}}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", "application/json");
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

    private JsonNode lastFormat() {
        return JSON.readTree(bodies.get(bodies.size() - 1)).path("output_config").path("format");
    }

    @Test
    void everyEngineSendsTheSchemaAsOutputConfigFormat() {
        for (LlmChat engine : engines()) {
            var out = engine.complete(ChatRequest.ofUser("classify", "I was charged twice").withSchema(SCHEMA));
            JsonNode format = lastFormat();
            assertThat(format.path("type").asString()).as(engine.activeProvider()).isEqualTo("json_schema");
            assertThat(format.path("schema").path("properties").path("label").path("enum").size()).as(engine.activeProvider()).isEqualTo(2);
            assertThat(format.path("schema").path("additionalProperties").asBoolean(true)).as(engine.activeProvider()).isFalse();
            assertThat(out.answer()).as(engine.activeProvider()).isEqualTo("{\"label\":\"BILLING\"}");
            assertThat(out.finishReason()).as(engine.activeProvider()).isEqualTo("end_turn");
        }
        assertThat(bodies).hasSize(3);
    }

    @Test
    void withoutASchemaNoEngineSendsOutputConfig() {
        for (LlmChat engine : engines()) engine.complete(ChatRequest.ofUser("classify", "hi"));
        assertThat(bodies).hasSize(3).allSatisfy(body -> assertThat(body).doesNotContain("output_config"));
    }

    @Test
    void theSchemaIsNotAlsoPastedIntoThePrompt() {
        // The point of native mode: the shape is enforced by the API, so the prompt does not carry (and the caller does not pay for) the schema text.
        for (LlmChat engine : engines()) engine.complete(ChatRequest.ofUser("classify", "I was charged twice").withSchema(SCHEMA));
        for (String body : bodies) {
            JsonNode root = JSON.readTree(body);
            String prompt = root.path("system").toString() + root.path("messages").toString();
            assertThat(prompt).doesNotContain("additionalProperties").doesNotContain("json_schema");
        }
    }
}
