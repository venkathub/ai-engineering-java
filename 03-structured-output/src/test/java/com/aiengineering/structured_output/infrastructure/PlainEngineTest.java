package com.aiengineering.structured_output.infrastructure;

import com.aiengineering.llm.plain.PlainLlmChat;
import com.aiengineering.plainllm.AnthropicMessages;
import com.aiengineering.structured_output.domain.model.ActionItem;
import com.aiengineering.structured_output.domain.model.InvoiceData;
import com.aiengineering.structured_output.domain.model.Triage;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.infrastructure.plain.PlainJsonCodec;
import com.aiengineering.structured_output.infrastructure.plain.PlainSchemaProvider;
import com.aiengineering.structured_output.infrastructure.plain.SchemaPromptStructuredLlm;
import com.aiengineering.structured_output.infrastructure.springai.BeanJsonCodec;
import com.aiengineering.structured_output.infrastructure.springai.BeanSchemaProvider;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The plain engine: parser parity with Spring AI's, the schema, and the structured call against a fake server. No key, no network. */
class PlainEngineTest {
    HttpServer server;
    final List<String> bodies = new ArrayList<>();
    volatile String modelText = "{}";

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String json = "{\"content\":[{\"type\":\"text\",\"text\":" + new tools.jackson.databind.json.JsonMapper().writeValueAsString(modelText)
                    + "}],\"usage\":{\"input_tokens\":300,\"output_tokens\":40},\"stop_reason\":\"end_turn\"}";
            byte[] b = json.getBytes(StandardCharsets.UTF_8);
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

    private SchemaPromptStructuredLlm llm() {
        return new SchemaPromptStructuredLlm(new PlainLlmChat(new AnthropicMessages("k", "claude-test", "http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, null), 1234));
    }

    @Test
    void bothCodecsAgreeOnWhatParsesAndWhatDoesNot() {
        var plain = new PlainJsonCodec();
        var springAi = new BeanJsonCodec();
        String[] inputs = {
                "{\"vendor\":\"ACME\",\"invoiceNumber\":\"1\",\"total\":50.10,\"currency\":\"USD\",\"lineItems\":[\"a\"]}",
                "{\"vendor\":\"ACME\",\"total\":null}",
                "```json\n{\"vendor\":\"ACME\"}\n```",
                "{\"vendor\":\"ACME\",\"unknownField\":1}",
                "Sure! Here is the invoice:", "{\"vendor\":", "{\"total\":\"fifty\"}", "[1,2,3]", ""};
        for (String in : inputs) {
            boolean plainOk = parses(() -> plain.read(in, InvoiceData.class));
            boolean springOk = parses(() -> springAi.read(in, InvoiceData.class));
            assertThat(plainOk).as("parity for: " + in).isEqualTo(springOk);
        }
        for (String in : new String[]{"{\"category\":\"BILLING\",\"priority\":\"HIGH\",\"summary\":\"x\"}", "{\"category\":\"REFUND\",\"priority\":\"HIGH\",\"summary\":\"x\"}"}) {
            assertThat(parses(() -> plain.read(in, Triage.class))).as(in).isEqualTo(parses(() -> springAi.read(in, Triage.class)));
        }
    }

    private static boolean parses(Runnable r) {
        try {
            r.run();
            return true;
        } catch (UnparseableOutput e) {
            return false;
        }
    }

    @Test
    void theSchemaListsTheSameFieldsAndEnumValuesAsSpringAis() {
        var plain = new PlainSchemaProvider();
        var springAi = new BeanSchemaProvider();
        for (String field : new String[]{"vendor", "invoiceNumber", "total", "currency", "lineItems"}) {
            assertThat(plain.jsonSchema(InvoiceData.class)).contains("\"" + field + "\"");
            assertThat(springAi.jsonSchema(InvoiceData.class)).contains("\"" + field + "\"");
        }
        for (String v : new String[]{"BILLING", "TECHNICAL", "ACCOUNT", "OTHER", "LOW", "MEDIUM", "HIGH"}) {
            assertThat(plain.jsonSchema(Triage.class)).contains(v);
        }
        assertThat(plain.jsonSchema(InvoiceData.class).length()).as("plain schema is the more compact one").isLessThan(springAi.jsonSchema(InvoiceData.class).length());
    }

    @Test
    void oneAppendsTheSchemaToTheSystemPromptAndParsesTheReply() {
        modelText = "```json\n{\"category\":\"BILLING\",\"priority\":\"HIGH\",\"summary\":\"Charged twice.\"}\n```";
        var out = llm().one("You triage.", "I was charged twice", Triage.class);
        assertThat(out.value().summary()).isEqualTo("Charged twice.");
        assertThat(out.usage().inputTokens()).isEqualTo(300);
        assertThat(out.usage().outputTokens()).isEqualTo(40);
        String body = bodies.get(0);
        assertThat(body).contains("You triage.").contains("JSON schema").contains("BILLING").contains("\"max_tokens\":1234").contains("I was charged twice");
    }

    @Test
    void manyParsesAListAndAnEmptyListIsFine() {
        modelText = "[{\"owner\":\"Asha\",\"task\":\"Send the deck\",\"due\":null}]";
        assertThat(llm().many("sys", "notes", ActionItem.class).value()).extracting(ActionItem::owner).containsExactly("Asha");
        assertThat(bodies.get(0)).contains("\\\"type\\\":\\\"array\\\"");
        modelText = "[]";
        assertThat(llm().many("sys", "notes", ActionItem.class).value()).isEmpty();
    }

    @Test
    void aBadReplyBecomesUnparseableOutputSoTheRetryLoopCanHandleIt() {
        modelText = "Sure! Here you go.";
        assertThatThrownBy(() -> llm().one("sys", "x", Triage.class)).isInstanceOf(UnparseableOutput.class);
        modelText = "{\"category\":\"REFUND\"}";
        assertThatThrownBy(() -> llm().one("sys", "x", Triage.class)).isInstanceOf(UnparseableOutput.class);
    }
}
