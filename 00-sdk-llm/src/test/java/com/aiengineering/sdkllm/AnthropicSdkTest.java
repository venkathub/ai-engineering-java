package com.aiengineering.sdkllm;

import com.aiengineering.plainllm.LlmHttpException;
import com.aiengineering.plainllm.MessagesRequest;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The official SDK against a fake Anthropic server (JDK HttpServer). No network, no real key. */
class AnthropicSdkTest {
    private HttpServer server;
    private final List<String> bodies = new ArrayList<>();
    private final List<String> keys = new ArrayList<>();
    private final List<String> versions = new ArrayList<>();
    private final AtomicInteger hits = new AtomicInteger();
    private volatile int status = 200;
    private volatile String reply;

    @BeforeEach
    void start() throws Exception {
        reply = "{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-test\",\"content\":[{\"type\":\"text\",\"text\":\"Hello\"}],"
                + "\"stop_reason\":\"end_turn\",\"stop_sequence\":null,\"usage\":{\"input_tokens\":7,\"output_tokens\":3}}";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            hits.incrementAndGet();
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            keys.add(ex.getRequestHeaders().getFirst("x-api-key"));
            versions.add(ex.getRequestHeaders().getFirst("anthropic-version"));
            byte[] b = reply.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", status == 200 && reply.startsWith("event:") ? "text/event-stream" : "application/json");
            ex.sendResponseHeaders(status, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private AnthropicSdk sdk(int retries) {
        return new AnthropicSdk("test-key-123", "claude-test", "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(2), Duration.ofSeconds(5), retries, null);
    }

    @Test
    void sendBuildsTheRequestWithTheSdkAndReadsTextAndUsage() {
        var r = sdk(0).send(new MessagesRequest("be brief", List.of(new com.aiengineering.plainllm.Turn("user", "hi")), 64, 0.2));
        assertThat(r.text()).isEqualTo("Hello");
        assertThat(r.inputTokens()).isEqualTo(7);
        assertThat(r.outputTokens()).isEqualTo(3);
        assertThat(r.stopReason()).isEqualTo("end_turn");
        assertThat(keys).containsExactly("test-key-123");
        assertThat(versions).containsExactly("2023-06-01");
        assertThat(bodies.get(0)).contains("\"model\":\"claude-test\"").contains("\"max_tokens\":64").contains("be brief").contains("\"temperature\":0.2");
    }

    @Test
    void noTemperatureMeansNoTemperatureField() {
        sdk(0).send(MessagesRequest.of(null, "hi", 10));
        assertThat(bodies.get(0)).doesNotContain("temperature").doesNotContain("\"system\"");
    }

    @Test
    void streamingDeliversTextDeltasAndTotals() {
        reply = """
                event: message_start
                data: {"type":"message_start","message":{"id":"m","type":"message","role":"assistant","model":"claude-test","content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":5,"output_tokens":1}}}

                event: content_block_start
                data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}

                event: content_block_delta
                data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hel"}}

                event: content_block_delta
                data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"lo"}}

                event: content_block_stop
                data: {"type":"content_block_stop","index":0}

                event: message_delta
                data: {"type":"message_delta","delta":{"stop_reason":"end_turn","stop_sequence":null},"usage":{"output_tokens":4}}

                event: message_stop
                data: {"type":"message_stop"}

                """;
        var pieces = new ArrayList<String>();
        var r = sdk(0).stream(MessagesRequest.of(null, "hi", 10), pieces::add);
        assertThat(pieces).containsExactly("Hel", "lo");
        assertThat(r.text()).isEqualTo("Hello");
        assertThat(r.inputTokens()).isEqualTo(5);
        assertThat(r.outputTokens()).isEqualTo(4);
        assertThat(r.stopReason()).isEqualTo("end_turn");
        assertThat(bodies.get(0)).contains("\"stream\":true");
    }

    @Test
    void aClientErrorIsReportedWithItsStatusAndNeverRetried() {
        status = 400;
        reply = "{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"bad sk-ant-api03-ABCDEFGHIJKLMNOP\"}}";
        assertThatThrownBy(() -> sdk(2).send(MessagesRequest.of(null, "hi", 10)))
                .isInstanceOfSatisfying(LlmHttpException.class, e -> {
                    assertThat(e.status()).isEqualTo(400);
                    assertThat(e.getMessage()).doesNotContain("ABCDEFGHIJKLMNOP");
                });
        assertThat(hits.get()).isEqualTo(1);
    }

    @Test
    void aServerErrorIsRetriedBySdkThenReported() {
        status = 500;
        reply = "{\"type\":\"error\",\"error\":{\"type\":\"api_error\",\"message\":\"boom\"}}";
        assertThatThrownBy(() -> sdk(1).send(MessagesRequest.of(null, "hi", 10))).isInstanceOf(LlmHttpException.class);
        assertThat(hits.get()).as("one try plus one SDK retry").isEqualTo(2);
    }

    @Test
    void aBlankKeyDoesNotBreakConstructionButFailsTheCallClearly() {
        var sdk = new AnthropicSdk(" ", "m", "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(1), Duration.ofSeconds(1), 0, null);
        assertThatThrownBy(() -> sdk.send(MessagesRequest.of(null, "hi", 10)))
                .isInstanceOfSatisfying(LlmHttpException.class, e -> assertThat(e.status()).isEqualTo(401));
        assertThat(hits.get()).isZero();
    }

    @Test
    void aSchemaGoesToTheApiAsOutputConfigFormat() {
        String schema = "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"enum\":[\"A\",\"B\"]}},\"required\":[\"label\"],\"additionalProperties\":false}";
        sdk(0).send(new MessagesRequest(null, List.of(new com.aiengineering.plainllm.Turn("user", "hi")), 64, null, schema));
        var body = new tools.jackson.databind.json.JsonMapper().readTree(bodies.get(0));
        assertThat(body.path("output_config").path("format").path("type").asString()).isEqualTo("json_schema");
        assertThat(body.path("output_config").path("format").path("schema").path("properties").path("label").path("enum").size()).isEqualTo(2);
        assertThat(body.path("output_config").path("format").path("schema").path("additionalProperties").asBoolean(true)).isFalse();
    }

    @Test
    void noSchemaMeansNoOutputConfig() {
        sdk(0).send(MessagesRequest.of(null, "hi", 10));
        assertThat(bodies.get(0)).doesNotContain("output_config");
    }
}
