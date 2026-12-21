package com.aiengineering.llm.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiengineering.llm.plain.PlainLlmToolChat;
import com.aiengineering.llm.sdk.SdkLlmToolChat;
import com.aiengineering.llm.springai.SpringAiLlmToolChat;
import com.aiengineering.plainllm.AnthropicMessages;
import com.aiengineering.sdkllm.AnthropicSdk;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tool calling on all three engines against a fake Anthropic server that records each request: no key, no network.
 * Every engine must send the same wire format and read the same reply, and none may run a tool itself.
 */
class ToolCallingTest {
    static final JsonMapper JSON = new JsonMapper();
    static final ToolSpec STATUS = new ToolSpec("order_status", "Looks up one order.",
            "{\"type\":\"object\",\"properties\":{\"orderId\":{\"type\":\"string\",\"description\":\"like ORD-1001\"}},\"required\":[\"orderId\"]}");
    static final String ASKS = "{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-test\",\"content\":["
            + "{\"type\":\"text\",\"text\":\"Let me look.\"},{\"type\":\"tool_use\",\"id\":\"toolu_1\",\"name\":\"order_status\",\"input\":{\"orderId\":\"ORD-1001\"}},"
            + "{\"type\":\"tool_use\",\"id\":\"toolu_2\",\"name\":\"order_status\",\"input\":{\"orderId\":\"ORD-1002\"}}],"
            + "\"stop_reason\":\"tool_use\",\"stop_sequence\":null,\"usage\":{\"input_tokens\":40,\"output_tokens\":12}}";
    static final String ANSWERS = "{\"id\":\"msg_2\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-test\",\"content\":["
            + "{\"type\":\"text\",\"text\":\"It has shipped.\"}],\"stop_reason\":\"end_turn\",\"stop_sequence\":null,\"usage\":{\"input_tokens\":70,\"output_tokens\":5}}";

    HttpServer server;
    final List<String> bodies = new ArrayList<>();
    volatile String reply = ASKS;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] b = reply.getBytes(StandardCharsets.UTF_8);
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

    private List<LlmToolChat> engines() {
        var plain = new PlainLlmToolChat(new AnthropicMessages("k", "claude-test", url(), Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, null), 256);
        var sdk = new SdkLlmToolChat(new AnthropicSdk("k", "claude-test", url(), Duration.ofSeconds(2), Duration.ofSeconds(5), 0, null), 256);
        var model = AnthropicChatModel.builder().options(AnthropicChatOptions.builder().apiKey("k").baseUrl(url()).model("claude-test").maxTokens(256).build()).build();
        return List.of(plain, sdk, new SpringAiLlmToolChat(model));
    }

    private JsonNode last() {
        return JSON.readTree(bodies.get(bodies.size() - 1));
    }

    @Test
    void everyEngineDeclaresTheToolAndReportsTheCallsWithoutRunningAnything() {
        for (LlmToolChat engine : engines()) {
            ToolOutcome out = engine.complete(new ToolRequest("You help with orders.", List.of(new ToolTurn.User("Where are ORD-1001 and ORD-1002?")), List.of(STATUS), null, 200, true));
            String who = engine.activeProvider();
            JsonNode tool = last().path("tools").path(0);
            assertThat(tool.path("name").asString()).as(who).isEqualTo("order_status");
            assertThat(tool.path("description").asString()).as(who).isEqualTo("Looks up one order.");
            assertThat(tool.path("input_schema").path("type").asString()).as(who).isEqualTo("object");
            assertThat(tool.path("input_schema").path("properties").path("orderId").path("type").asString()).as(who).isEqualTo("string");
            assertThat(tool.path("input_schema").path("required").path(0).asString()).as(who).isEqualTo("orderId");
            assertThat(last().path("tool_choice").path("type").asString()).as(who).isEqualTo("auto");
            assertThat(last().path("tool_choice").path("disable_parallel_tool_use").asBoolean(false)).as(who).isFalse();
            assertThat(last().path("model").asString()).as(who).isEqualTo("claude-test");
            assertThat(last().path("messages")).as(who).hasSize(1);
            assertThat(last().path("max_tokens").asInt()).as(who).isEqualTo(200);
            assertThat(last().path("system").toString()).as(who).contains("You help with orders.");

            assertThat(out.calls()).as(who).extracting(ToolCall::id).containsExactly("toolu_1", "toolu_2");
            assertThat(out.calls()).as(who).extracting(ToolCall::name).containsOnly("order_status");
            assertThat(JSON.readTree(out.calls().get(0).arguments()).path("orderId").asString()).as(who).isEqualTo("ORD-1001");
            assertThat(out.text()).as(who).isEqualTo("Let me look.");
            assertThat(out.finishReason()).as(who).isEqualTo("tool_use");
            assertThat(out.inputTokens()).as(who).isEqualTo(40);
            assertThat(out.outputTokens()).as(who).isEqualTo(12);
        }
        assertThat(bodies).as("one request per engine: no engine went on to a second call by itself").hasSize(3);
    }

    @Test
    void everyEngineSendsTheCallsAndTheirResultsBackInAnthropicsShape() {
        reply = ANSWERS;
        List<ToolTurn> turns = List.of(new ToolTurn.User("Where is ORD-1001?"),
                new ToolTurn.Assistant("Let me look.", List.of(new ToolCall("toolu_1", "order_status", "{\"orderId\":\"ORD-1001\"}"), new ToolCall("toolu_2", "order_status", "{\"orderId\":\"ORD-9\"}"))),
                new ToolTurn.Results(List.of(new ToolResult("toolu_1", "order_status", "SHIPPED", false), new ToolResult("toolu_2", "order_status", "No such order.", true))));
        for (LlmToolChat engine : engines()) {
            ToolOutcome out = engine.complete(new ToolRequest(null, turns, List.of(STATUS), null, null, true));
            String who = engine.activeProvider();
            JsonNode messages = last().path("messages");
            assertThat(messages.size()).as(who).isEqualTo(3);
            assertThat(last().path("max_tokens").asInt()).as(who + ": no figure in the request means the configured one, on every engine").isEqualTo(256);
            assertThat(last().path("model").asString()).as(who).isEqualTo("claude-test");
            JsonNode asked = messages.path(1);
            assertThat(asked.path("content").path(0).path("type").asString()).as(who + ": text comes before the tool requests").isEqualTo("text");
            assertThat(messages.path(2).path("content").path(0).has("is_error") && messages.path(2).path("content").path(0).path("is_error").asBoolean())
                    .as(who + ": a result that worked is not flagged").isFalse();
            assertThat(asked.path("role").asString()).as(who).isEqualTo("assistant");
            List<JsonNode> uses = new ArrayList<>();
            for (JsonNode block : asked.path("content")) if ("tool_use".equals(block.path("type").asString())) uses.add(block);
            assertThat(uses).as(who).hasSize(2);
            assertThat(uses.get(0).path("id").asString()).as(who).isEqualTo("toolu_1");
            assertThat(uses.get(0).path("input").path("orderId").asString()).as(who).isEqualTo("ORD-1001");
            JsonNode results = messages.path(2);
            assertThat(results.path("role").asString()).as(who + ": results travel as a user message").isEqualTo("user");
            assertThat(results.path("content").path(0).path("type").asString()).as(who).isEqualTo("tool_result");
            assertThat(results.path("content").path(0).path("tool_use_id").asString()).as(who).isEqualTo("toolu_1");
            assertThat(results.path("content").path(0).toString()).as(who).contains("SHIPPED");
            assertThat(results.path("content").path(1).path("tool_use_id").asString()).as(who).isEqualTo("toolu_2");
            assertThat(results.path("content").path(1).toString()).as(who + ": the failure reaches the model").contains("No such order.");
            assertThat(out.calls()).as(who).isEmpty();
            assertThat(out.text()).as(who).isEqualTo("It has shipped.");
            assertThat(out.finishReason()).as(who).isEqualTo("end_turn");
        }
    }

    /** Spring AI's tool result has no error flag, so that engine marks a failure in the text. The other two set is_error. */
    @Test
    void aFailedCallIsFlaggedWhereTheEngineCanAndWordedWhereItCannot() {
        reply = ANSWERS;
        List<ToolTurn> turns = List.of(new ToolTurn.User("q"), new ToolTurn.Assistant("", List.of(new ToolCall("toolu_1", "order_status", "{}"))),
                new ToolTurn.Results(List.of(new ToolResult("toolu_1", "order_status", "orderId is missing", true))));
        List<LlmToolChat> engines = engines();
        for (int i = 0; i < engines.size(); i++) {
            engines.get(i).complete(new ToolRequest(null, turns, List.of(STATUS), null, null, true));
            JsonNode result = last().path("messages").path(2).path("content").path(0);
            if (i < 2) assertThat(result.path("is_error").asBoolean(false)).as(engines.get(i).activeProvider()).isTrue();
            else assertThat(result.toString()).as(engines.get(i).activeProvider()).contains("ERROR: orderId is missing");
            assertThat(last().path("messages").path(1).path("content").toString()).as("no empty text block").doesNotContain("\"text\":\"\"");
        }
    }

    @Test
    void theToolChoiceAndTheOneCallAtATimeSwitchReachTheWire() {
        for (LlmToolChat engine : engines()) {
            String who = engine.activeProvider();
            engine.complete(new ToolRequest(null, List.of(new ToolTurn.User("q")), List.of(STATUS), ToolChoice.ANY, null, false));
            assertThat(last().path("tool_choice").path("type").asString()).as(who).isEqualTo("any");
            assertThat(last().path("tool_choice").path("disable_parallel_tool_use").asBoolean(false)).as(who).isTrue();
            engine.complete(new ToolRequest(null, List.of(new ToolTurn.User("q")), List.of(STATUS), ToolChoice.tool("order_status"), null, true));
            assertThat(last().path("tool_choice").path("type").asString()).as(who).isEqualTo("tool");
            assertThat(last().path("tool_choice").path("name").asString()).as(who).isEqualTo("order_status");
            engine.complete(new ToolRequest(null, List.of(new ToolTurn.User("q")), List.of(STATUS), ToolChoice.NONE, null, true));
            assertThat(last().path("tool_choice").path("type").asString()).as(who).isEqualTo("none");
            assertThat(last().path("tool_choice").has("disable_parallel_tool_use")).as(who + ": the switch means nothing when no tool may be called").isFalse();
            engine.complete(new ToolRequest(null, List.of(new ToolTurn.User("q")), List.of(STATUS), ToolChoice.AUTO, null, false));
            assertThat(last().path("tool_choice").path("type").asString()).as(who).isEqualTo("auto");
            assertThat(last().path("tool_choice").path("disable_parallel_tool_use").asBoolean(false)).as(who + ": one call at a time with auto").isTrue();
            engine.complete(new ToolRequest(null, List.of(new ToolTurn.User("q")), List.of(STATUS), ToolChoice.tool("order_status"), null, false));
            assertThat(last().path("tool_choice").path("disable_parallel_tool_use").asBoolean(false)).as(who + ": one call at a time with a named tool").isTrue();
        }
    }

    /** A blank text next to tool requests must not travel as a text block: the provider refuses a block with only blanks. */
    @Test
    void anAssistantTurnWithOnlyBlanksAsTextSendsNoTextBlock() {
        reply = ANSWERS;
        List<ToolTurn> turns = List.of(new ToolTurn.User("q"), new ToolTurn.Assistant("\n  ", List.of(new ToolCall("toolu_1", "order_status", "{\"orderId\":\"ORD-1001\"}"))),
                new ToolTurn.Results(List.of(new ToolResult("toolu_1", "order_status", "SHIPPED", false))));
        for (LlmToolChat engine : engines()) {
            engine.complete(new ToolRequest(null, turns, List.of(STATUS), null, null, true));
            JsonNode content = last().path("messages").path(1).path("content");
            assertThat(content).as(engine.activeProvider()).hasSize(1);
            assertThat(content.path(0).path("type").asString()).as(engine.activeProvider()).isEqualTo("tool_use");
        }
    }

    /** What is wrong with a request is found when it is built, the same way for every engine, and before any call is made. */
    @Test
    void aBadToolOrToolChoiceIsRefusedBeforeAnyEngineSeesIt() {
        assertThatThrownBy(() -> new ToolSpec("t", "d", "not json")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("must be a JSON object");
        assertThatThrownBy(() -> new ToolSpec("t", "d", "[1]")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ToolSpec("t", "d", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ToolSpec(" ", "d", "{}")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("needs a name");
        assertThat(new ToolSpec("t", null, "{}").description()).isEmpty();
        assertThatThrownBy(() -> new ToolChoice("required", null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("auto, any, tool or none");
        assertThatThrownBy(() -> ToolChoice.tool(null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("needs the name");
        assertThat(new ToolChoice("any", "ignored").name()).isNull();
        assertThat(bodies).isEmpty();
    }

    @Test
    void withoutToolsNoEngineSendsToolFields() {
        reply = ANSWERS;
        for (LlmToolChat engine : engines()) {
            engine.complete(new ToolRequest(null, List.of(new ToolTurn.User("hi")), List.of(), null, null, true));
            assertThat(last().has("tools")).as(engine.activeProvider()).isFalse();
            assertThat(last().has("tool_choice")).as(engine.activeProvider()).isFalse();
        }
    }
}
