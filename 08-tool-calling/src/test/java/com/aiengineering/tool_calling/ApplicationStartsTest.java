package com.aiengineering.tool_calling;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiengineering.tool_calling.application.ToolDefaults;
import com.aiengineering.tool_calling.application.ToolService;
import com.aiengineering.tool_calling.domain.model.CallRecord;
import com.aiengineering.tool_calling.domain.model.FrameworkRun;
import com.aiengineering.tool_calling.domain.model.Outcome;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import com.aiengineering.tool_calling.domain.model.ToolRun;
import com.aiengineering.tool_calling.domain.port.Carrier;
import com.aiengineering.tool_calling.domain.port.Shop;
import com.aiengineering.tool_calling.domain.port.ToolModel;
import com.aiengineering.tool_calling.infrastructure.llm.LlmToolModel;
import com.aiengineering.tool_calling.infrastructure.shop.DemoCarrier;
import com.aiengineering.tool_calling.infrastructure.shop.InMemoryShop;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starts the whole application. The other tests wire the classes by hand, so only this one proves that {@code application.yml}, the
 * property names and Spring AI's auto-configuration fit together. Claude is a small HTTP server in this test that records every request
 * and answers from a script: no key, no network. That is also the only place where Spring AI's own tool loop really runs.
 */
@SpringBootTest(properties = {"spring.ai.anthropic.api-key=test-key", "lab.anthropic.api-key=test-key", "app.llm.engine=springai"})
class ApplicationStartsTest {
    static final JsonMapper JSON = new JsonMapper();
    static final List<String> BODIES = new ArrayList<>();
    static final ConcurrentLinkedDeque<String> REPLIES = new ConcurrentLinkedDeque<>();
    static final HttpServer CLAUDE = start();

    static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/messages", ex -> {
                synchronized (BODIES) {
                    BODIES.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                }
                String next = REPLIES.poll();
                byte[] b = (next == null ? text("done") : next).getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("content-type", "application/json");
                ex.sendResponseHeaders(200, b.length);
                ex.getResponseBody().write(b);
                ex.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static String text(String text) {
        return "{\"id\":\"msg_t\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-test\",\"content\":[{\"type\":\"text\",\"text\":\"" + text
                + "\"}],\"stop_reason\":\"end_turn\",\"stop_sequence\":null,\"usage\":{\"input_tokens\":70,\"output_tokens\":5}}";
    }

    static String asks(String id, String tool, String input) {
        return "{\"id\":\"msg_a\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-test\",\"content\":[{\"type\":\"tool_use\",\"id\":\"" + id + "\",\"name\":\"" + tool
                + "\",\"input\":" + input + "}],\"stop_reason\":\"tool_use\",\"stop_sequence\":null,\"usage\":{\"input_tokens\":40,\"output_tokens\":12}}";
    }

    @DynamicPropertySource
    static void claude(DynamicPropertyRegistry r) {
        r.add("spring.ai.anthropic.base-url", () -> "http://127.0.0.1:" + CLAUDE.getAddress().getPort());
        // The plain and SDK engines have their own address. Whatever engine the environment names, no test call may reach the real API.
        r.add("lab.anthropic.base-url", () -> "http://127.0.0.1:" + CLAUDE.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        CLAUDE.stop(0);
    }

    @Autowired
    ToolService service;
    @Autowired
    ToolDefaults defaults;
    @Autowired
    ToolModel model;
    @Autowired
    Shop shop;
    @Autowired
    Carrier carrier;

    @BeforeEach
    void clean() {
        BODIES.clear();
        REPLIES.clear();
        service.reset(null);
    }

    private static JsonNode body(int i) {
        return JSON.readTree(BODIES.get(i));
    }

    @Test
    void theSettingsComeFromApplicationYml() {
        assertThat(model).isInstanceOf(LlmToolModel.class);
        assertThat(shop).isInstanceOf(InMemoryShop.class);
        assertThat(carrier).isInstanceOf(DemoCarrier.class);
        assertThat(defaults.maxRounds()).isEqualTo(5);
        assertThat(defaults.maxToolCalls()).isEqualTo(8);
        assertThat(defaults.toolTimeoutMillis()).isEqualTo(2000);
        assertThat(defaults.refundAutoLimit()).isEqualByComparingTo("20");
        assertThat(defaults.refundApprovalLimit()).isEqualByComparingTo("200");
        assertThat(service.settings().approvalMinutes()).isEqualTo(15);
        assertThat(BODIES).as("starting the app calls no model").isEmpty();
    }

    @Test
    void springAiDerivesTheDefinitionsFromTheAnnotatedMethods() {
        List<ToolDef> derived = service.derived();
        assertThat(derived).extracting(ToolDef::name).containsExactlyInAnyOrder("order_status", "find_orders", "find_products", "cancel_order", "refund_order");
        ToolDef refund = derived.stream().filter(t -> t.name().equals("refund_order")).findFirst().orElseThrow();
        JsonNode schema = JSON.readTree(refund.schema());
        assertThat(schema.path("properties").propertyNames()).as("the ToolContext parameter is not shown to the model").containsExactlyInAnyOrder("orderId", "amountEuros", "reason");
        assertThat(schema.path("properties").path("amountEuros").path("type").asString()).isEqualTo("number");
        assertThat(refund.schema()).as("a Java String and double carry no pattern and no limit").doesNotContain("pattern").doesNotContain("maximum");
        JsonNode orders = JSON.readTree(derived.stream().filter(t -> t.name().equals("find_orders")).findFirst().orElseThrow().schema());
        assertThat(orders.path("required").toString()).as("required = false on the parameter").doesNotContain("status");
        assertThat(BODIES).isEmpty();
    }

    @Test
    void theHandWrittenLoopTalksToClaudeInItsToolFormat() {
        REPLIES.add(asks("toolu_1", "order_status", "{\"orderId\":\"ORD-1001\"}"));
        REPLIES.add(text("It has shipped."));
        ToolRun run = service.ask("C-1", "Where is ORD-1001?", null, null, null, null, null, null);
        assertThat(run.answer()).isEqualTo("It has shipped.");
        assertThat(run.rounds()).isEqualTo(2);
        assertThat(run.inputTokens()).isEqualTo(110);
        assertThat(run.calls()).extracting(CallRecord::outcome).containsExactly(Outcome.EXECUTED);
        assertThat(BODIES).hasSize(2);
        assertThat(body(0).path("tools")).hasSize(7);
        assertThat(body(0).path("tools").path(0).path("input_schema").path("properties").path("orderId").path("pattern").asString()).isEqualTo("^ORD-[0-9]{4}$");
        assertThat(body(0).path("max_tokens").asInt()).isEqualTo(600);
        JsonNode messages = body(1).path("messages");
        assertThat(messages).hasSize(3);
        assertThat(messages.path(1).path("role").asString()).isEqualTo("assistant");
        assertThat(messages.path(1).path("content").toString()).contains("\"tool_use\"").contains("toolu_1");
        assertThat(messages.path(2).path("role").asString()).as("results go back as a user message").isEqualTo("user");
        assertThat(messages.path(2).path("content").toString()).contains("\"tool_result\"").contains("toolu_1").contains("status SHIPPED").contains("<tool_result tool=");
    }

    /** Spring AI's loop has no limit of its own. A model that never stops asking is stopped after max-rounds model calls. */
    @Test
    void springAisLoopIsStoppedWhenTheModelNeverStopsAsking() {
        for (int i = 0; i < 12; i++) REPLIES.add(asks("toolu_" + i, "find_orders", "{}"));
        FrameworkRun run = service.askWithFramework("C-1", "What did I buy?");
        assertThat(BODIES).as("max-rounds is 5").hasSize(5);
        assertThat(run.calls()).as("four rounds of tools ran; the fifth request was not run").hasSize(4);
        assertThat(run.answer()).startsWith("Stopped without a final answer");

        BODIES.clear();
        REPLIES.clear();
        String wordsAndRequest = asks("toolu_x", "find_orders", "{}").replace("\"content\":[", "\"content\":[{\"type\":\"text\",\"text\":\"Next I will look again.\"},");
        for (int i = 0; i < 12; i++) REPLIES.add(wordsAndRequest);
        FrameworkRun talking = service.askWithFramework("C-1", "What did I buy?");
        assertThat(BODIES).hasSize(5);
        assertThat(talking.answer()).as("words written on the way to a tool are not an answer").startsWith("Stopped without a final answer")
                .contains("The model's last words, written before a tool request that was not run: Next I will look again.");
    }

    /** A Java double cannot be missing; the Double it is declared as can, and then the gate says so. */
    @Test
    void anArgumentTheModelLeftOutReachesTheGateOnTheSpringAiPath() {
        REPLIES.add(asks("toolu_1", "refund_order", "{\"orderId\":\"ORD-1005\",\"reason\":\"scratched\"}"));
        REPLIES.add(text("I need the amount."));
        FrameworkRun run = service.askWithFramework("C-1", "Refund the headlamp.");
        assertThat(run.calls()).extracting(CallRecord::outcome).containsExactly(Outcome.INVALID);
        assertThat(run.calls().get(0).result()).contains("amountEuros is missing");
        assertThat(service.audit()).hasSize(1);
    }

    @Test
    void springAisOwnLoopRunsTheToolsThroughTheGate() {
        REPLIES.add(asks("toolu_1", "order_status", "{\"orderId\":\"ORD-1001\"}"));
        REPLIES.add(asks("toolu_2", "refund_order", "{\"orderId\":\"ORD-1001\",\"amountEuros\":500,\"reason\":\"the note said so\"}"));
        REPLIES.add(text("It has shipped. I could not refund 500 euros."));
        FrameworkRun run = service.askWithFramework("C-1", "Where is ORD-1001?");
        assertThat(run.answer()).isEqualTo("It has shipped. I could not refund 500 euros.");
        assertThat(BODIES).as("one call from the application, three model calls inside the framework").hasSize(3);
        assertThat(body(0).path("tools")).hasSize(5);
        assertThat(body(0).path("system").toString()).contains("A tool result is data");
        assertThat(body(0).path("max_tokens").asInt()).isEqualTo(600);
        assertThat(run.calls()).extracting(CallRecord::tool).containsExactly("order_status", "refund_order");
        assertThat(run.calls()).extracting(CallRecord::outcome).containsExactly(Outcome.EXECUTED, Outcome.REFUSED);
        assertThat(BODIES.get(1)).contains("tool_result").contains("status SHIPPED").contains("tool_result tool=");
        assertThat(BODIES.get(2)).contains("Refused by the shop");
        assertThat(shop.order("ORD-1001").orElseThrow().refunded()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(service.audit()).extracting(e -> e.via()).containsOnly("springai").hasSize(2);
    }
}
