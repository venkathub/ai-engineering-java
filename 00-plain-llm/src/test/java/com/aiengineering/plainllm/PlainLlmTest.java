package com.aiengineering.plainllm;

import com.aiengineering.plainllm.json.JsonReplyException;
import com.aiengineering.plainllm.json.RecordJson;
import com.aiengineering.plainllm.json.RecordSchema;
import com.aiengineering.plainllm.template.Templates;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The plain client against a tiny fake Anthropic server (JDK HttpServer), plus the template and JSON helpers. No key, no network. */
class PlainLlmTest {
    enum Kind { A, B }
    record Item(String name, BigDecimal price, Kind kind, List<String> tags) {}
    record Address(String city, Kind kind) {}
    record Customer(String name, Address home, List<Address> others) {}
    record Node(String label, List<Node> children) {}
    record Person(String name, @com.aiengineering.plainllm.json.MayBeAbsent Address home, Address work) {}

    HttpServer server;
    final List<String> bodies = new ArrayList<>();
    final List<String> keys = new ArrayList<>();
    final AtomicInteger calls = new AtomicInteger();
    volatile int failFirst;           // answer this status for the first N calls
    volatile String reply = "{\"content\":[{\"type\":\"text\",\"text\":\"Hello\"}],\"usage\":{\"input_tokens\":11,\"output_tokens\":3},\"stop_reason\":\"end_turn\"}";
    volatile String sse = "";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            keys.add(ex.getRequestHeaders().getFirst("x-api-key"));
            int n = calls.incrementAndGet();
            boolean stream = bodies.get(bodies.size() - 1).contains("\"stream\":true");
            String out = n <= failFirst ? "{\"error\":{\"message\":\"overloaded sk-secret12345\"}}" : (stream ? sse : reply);
            int status = n <= failFirst ? failStatus : 200;
            byte[] b = out.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", stream && status == 200 ? "text/event-stream" : "application/json");
            ex.sendResponseHeaders(status, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
    }

    volatile int failStatus = 529;

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private AnthropicMessages client(int attempts) {
        return new AnthropicMessages("test-key-1", "claude-test", "http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(2), Duration.ofSeconds(5), attempts, 1, null);
    }

    @Test
    void sendBuildsTheRequestAndReadsTextAndUsage() {
        var r = client(1).send(new MessagesRequest("be brief", List.of(new Turn("user", "hi"), new Turn("assistant", "yo"), new Turn("user", "again")), 99, 0.5));
        assertThat(r.text()).isEqualTo("Hello");
        assertThat(r.inputTokens()).isEqualTo(11);
        assertThat(r.outputTokens()).isEqualTo(3);
        assertThat(r.stopReason()).isEqualTo("end_turn");
        String body = bodies.get(0);
        assertThat(body).contains("\"model\":\"claude-test\"").contains("\"max_tokens\":99").contains("\"system\":\"be brief\"").contains("\"temperature\":0.5")
                .contains("{\"role\":\"assistant\",\"content\":\"yo\"}").doesNotContain("\"stream\"");
        assertThat(keys).containsExactly("test-key-1");
    }

    @Test
    void noSystemAndNoTemperatureMeansNeitherFieldIsSent() {
        client(1).send(MessagesRequest.of(null, "hi", 10));
        assertThat(bodies.get(0)).doesNotContain("system").doesNotContain("temperature");
    }

    @Test
    void overloadedIsRetriedAndThenSucceeds() {
        failFirst = 2;
        var r = client(3).send(MessagesRequest.of(null, "hi", 10));
        assertThat(r.text()).isEqualTo("Hello");
        assertThat(calls.get()).isEqualTo(3);
    }

    @Test
    void aClientErrorIsNotRetriedAndItsMessageIsScrubbed() {
        failFirst = 5;
        failStatus = 400;
        assertThatThrownBy(() -> client(3).send(MessagesRequest.of(null, "hi", 10)))
                .isInstanceOfSatisfying(LlmHttpException.class, e -> {
                    assertThat(e.status()).isEqualTo(400);
                    assertThat(e.getMessage()).contains("overloaded").doesNotContain("sk-secret12345").contains("[key redacted]");
                });
        assertThat(calls.get()).as("a 4xx is an answer, not a transient failure").isEqualTo(1);
    }

    @Test
    void givingUpAfterTheLastAttemptReportsTheStatus() {
        failFirst = 9;
        assertThatThrownBy(() -> client(2).send(MessagesRequest.of(null, "hi", 10))).isInstanceOfSatisfying(LlmHttpException.class, e -> assertThat(e.status()).isEqualTo(529));
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void aDeadServerIsANetworkFailureWithAPlainMessage() {
        var dead = new AnthropicMessages("k", "m", "http://127.0.0.1:1", Duration.ofMillis(300), Duration.ofSeconds(1), 2, 1, null);
        assertThatThrownBy(() -> dead.send(MessagesRequest.of(null, "hi", 10))).isInstanceOfSatisfying(LlmHttpException.class, e -> {
            assertThat(e.status()).isZero();
            assertThat(e.getMessage()).contains("did not answer").contains("2 attempt");
        });
    }

    @Test
    void streamingReadsTextPiecesAndTheTotals() {
        sse = "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"usage\":{\"input_tokens\":21}}}\n\n"
                + "event: ping\ndata: {\"type\":\"ping\"}\n\n"
                + "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"Hel\"}}\n\n"
                + "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"lo\"}}\n\n"
                + "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":7}}\n\n"
                + "data: {\"type\":\"message_stop\"}\n\n";
        List<String> pieces = new ArrayList<>();
        var r = client(1).stream(MessagesRequest.of(null, "hi", 10), pieces::add);
        assertThat(pieces).containsExactly("Hel", "lo");
        assertThat(r.text()).isEqualTo("Hello");
        assertThat(r.inputTokens()).isEqualTo(21);
        assertThat(r.outputTokens()).isEqualTo(7);
        assertThat(r.stopReason()).isEqualTo("end_turn");
        assertThat(bodies.get(0)).contains("\"stream\":true");
    }

    @Test
    void aStreamErrorEventBecomesAnException() {
        sse = "data: {\"type\":\"error\",\"error\":{\"message\":\"boom sk-abcdef1234\"}}\n\n";
        assertThatThrownBy(() -> client(1).stream(MessagesRequest.of(null, "hi", 10), s -> { }))
                .isInstanceOf(LlmHttpException.class).hasMessageContaining("boom").hasMessageNotContaining("sk-abcdef1234");
    }

    // ------------------------------------------------------------------ templates

    @Test
    void templatesFillInOnePassAndKeepInsertedBracesLiteral() {
        assertThat(Templates.render("You are a {role}. Text: {text}", Map.of("role", "lawyer", "text", "has {role} and $1 and \\ inside")))
                .isEqualTo("You are a lawyer. Text: has {role} and $1 and \\ inside");
        assertThat(Templates.render("<text>\n{text}\n</text>", Map.of("text", "x"))).isEqualTo("<text>\nx\n</text>");
        assertThatThrownBy(() -> Templates.render("Hi {name}", Map.of())).hasMessageContaining("name");
        assertThat(Templates.render("keep {not a var} and {1}", Map.of())).isEqualTo("keep {not a var} and {1}");
    }

    // ------------------------------------------------------------------ schema and parsing

    @Test
    void theSchemaDescribesFieldsEnumsListsAndRequiredKeys() {
        String s = RecordSchema.of(Item.class);
        assertThat(s).contains("\"name\":{\"type\":[\"string\",\"null\"]}").contains("\"price\":{\"type\":[\"number\",\"null\"]}")
                .contains("\"enum\":[\"A\",\"B\",null]").contains("\"tags\":{\"type\":[\"array\",\"null\"],\"items\":{\"type\":[\"string\",\"null\"]}}")
                .contains("\"required\":[\"name\",\"price\",\"kind\",\"tags\"]");
        assertThat(RecordSchema.ofList(Item.class)).startsWith("{\"type\":\"array\",\"items\":{\"type\":\"object\"");
        assertThatThrownBy(() -> RecordSchema.of(Thread.class)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parsingHandlesFencesNullsAndExtraProperties() {
        var item = RecordJson.read("```json\n{\"name\":\"x\",\"price\":1.50,\"kind\":\"A\",\"tags\":[\"t\"],\"extra\":1}\n```", Item.class);
        assertThat(item.name()).isEqualTo("x");
        assertThat(item.price()).isEqualByComparingTo("1.5");
        assertThat(item.kind()).isEqualTo(Kind.A);
        var sparse = RecordJson.read("{\"name\":\"y\",\"price\":null}", Item.class);
        assertThat(sparse.price()).isNull();
        assertThat(sparse.kind()).isNull();
        assertThat(RecordJson.readList("[{\"name\":\"a\"},{\"name\":\"b\"}]", Item.class)).extracting(Item::name).containsExactly("a", "b");
        assertThat(RecordJson.readList("[]", Item.class)).isEmpty();
    }

    @Test
    void badRepliesFailWithOneShortLine() {
        for (String bad : new String[]{"Sure! Here you go", "{\"name\":", "{\"price\":\"fifty\"}", "{\"kind\":\"Z\"}", "[1,2]", "", "null"}) {
            assertThatThrownBy(() -> RecordJson.read(bad, Item.class)).as(bad).isInstanceOf(JsonReplyException.class)
                    .satisfies(e -> assertThat(e.getMessage()).isNotBlank().doesNotContain("\n").hasSizeLessThanOrEqualTo(203));
        }
        assertThatThrownBy(() -> RecordJson.readList("{\"name\":\"a\"}", Item.class)).isInstanceOf(JsonReplyException.class);
    }

    @Test
    void thePromptTravelsWithTheModelObservationAsLayersNotAsATag() {
        var reg = io.micrometer.observation.ObservationRegistry.create();
        var seen = new java.util.ArrayList<Object>();
        var tags = new java.util.ArrayList<String>();
        reg.observationConfig().observationHandler(new io.micrometer.observation.ObservationHandler<io.micrometer.observation.Observation.Context>() {
            @Override public boolean supportsContext(io.micrometer.observation.Observation.Context c) { return true; }
            @Override public void onStop(io.micrometer.observation.Observation.Context c) {
                seen.add(c.get(Spans.PROMPT_KEY));
                c.getAllKeyValues().forEach(kv -> tags.add(kv.getKey() + "=" + kv.getValue()));
            }
        });
        var obs = Spans.model(reg, "plain", "m", 100, null);
        Spans.prompt(obs, "Be brief.", java.util.List.of(new Turn("user", "my name is Ravi"), new Turn("assistant", "hi Ravi"), new Turn("user", "who am I?")));
        obs.stop();
        assertThat(seen.get(0)).isEqualTo(java.util.List.of(
                java.util.Map.of("kind", "system", "text", "Be brief."),
                java.util.Map.of("kind", "memory", "text", "user: my name is Ravi"),
                java.util.Map.of("kind", "memory", "text", "assistant: hi Ravi"),
                java.util.Map.of("kind", "you", "text", "who am I?")));
        assertThat(String.join(" ", tags)).doesNotContain("Ravi").doesNotContain("Be brief");
    }

    // ------------------------------------------------------------------ provider-native structured output

    @Test
    void theStrictSchemaIsWhatTheProviderGrammarAccepts() {
        String s = RecordSchema.strictOf(Item.class);
        assertThat(s).startsWith("{\"type\":\"object\"").endsWith("\"additionalProperties\":false}")
                .contains("\"name\":{\"anyOf\":[{\"type\":\"string\"},{\"type\":\"null\"}]}")      // "not in the text" is anyOf [X, null]
                .contains("\"kind\":{\"anyOf\":[{\"type\":\"string\",\"enum\":[\"A\",\"B\"]},{\"type\":\"null\"}]}")
                .contains("\"tags\":{\"anyOf\":[{\"type\":\"array\",\"items\":{\"type\":\"string\"}},{\"type\":\"null\"}]}")
                .contains("\"required\":[\"name\",\"price\",\"kind\",\"tags\"]")
                .doesNotContain("\"type\":[");                                                               // the plain form's type arrays are not used
        assertThat(RecordSchema.strictList(Item.class)).startsWith("{\"type\":\"object\",\"properties\":{\"items\":{\"type\":\"array\",\"items\":{\"type\":\"object\"")
                .endsWith("\"required\":[\"items\"],\"additionalProperties\":false}");
        // both are valid JSON
        assertThat(new tools.jackson.databind.json.JsonMapper().readTree(RecordSchema.strictList(Item.class)).path("required").size()).isEqualTo(1);
    }

    @Test
    void aSchemaGoesToTheApiAsOutputConfigFormat() {
        String schema = RecordSchema.strictOf(Item.class);
        client(1).send(new MessagesRequest(null, List.of(new Turn("user", "hi")), 100, null, schema));
        var body = new tools.jackson.databind.json.JsonMapper().readTree(bodies.get(0));
        assertThat(body.path("output_config").path("format").path("type").asString()).isEqualTo("json_schema");
        assertThat(body.path("output_config").path("format").path("schema").path("additionalProperties").asBoolean(true)).isFalse();
        assertThat(body.path("output_config").path("format").path("schema").path("required").size()).isEqualTo(4);
        assertThat(body.has("temperature")).isFalse();
    }

    @Test
    void withoutASchemaTheRequestHasNoOutputConfig() {
        client(1).send(MessagesRequest.of(null, "hi", 100));
        assertThat(bodies.get(0)).doesNotContain("output_config");
    }

    @Test
    void aListInsideTheItemsWrapperIsReadBack() {
        assertThat(RecordJson.readItems("{\"items\":[{\"name\":\"a\",\"price\":1.5,\"kind\":\"A\",\"tags\":null}]}", Item.class))
                .extracting(Item::name, Item::price).containsExactly(org.assertj.core.groups.Tuple.tuple("a", new BigDecimal("1.5")));
        assertThat(RecordJson.readItems("{\"items\":[]}", Item.class)).isEmpty();
        assertThatThrownBy(() -> RecordJson.readItems("{\"other\":1}", Item.class)).isInstanceOf(JsonReplyException.class).hasMessageContaining("items");
        assertThatThrownBy(() -> RecordJson.readItems("{\"items\":[{\"kind\":\"Z\"}]}", Item.class)).isInstanceOf(JsonReplyException.class);
    }

    @Test
    void nestedRecordsAndListsOfRecordsAreInlinedStrictAtEveryLevel() {
        String s = RecordSchema.strictOf(Customer.class);
        var root = new tools.jackson.databind.json.JsonMapper().readTree(s);
        var home = root.path("properties").path("home");
        assertThat(home.path("type").asString()).isEqualTo("object");                      // a nested record is a required object, not nullable
        assertThat(home.path("additionalProperties").asBoolean(true)).isFalse();
        assertThat(home.path("required").size()).isEqualTo(2);
        var others = root.path("properties").path("others").path("anyOf").get(0);          // a list may be null, its elements are strict objects
        assertThat(others.path("type").asString()).isEqualTo("array");
        assertThat(others.path("items").path("additionalProperties").asBoolean(true)).isFalse();
        assertThat(RecordSchema.strictList(Customer.class)).contains("\"home\":{\"type\":\"object\"");
    }

    @Test
    void aRecursiveTypeIsRefusedWithTheCyclePathNotAStackOverflow() {
        assertThatThrownBy(() -> RecordSchema.strictOf(Node.class)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot be recursive").hasMessageContaining("Node > Node");
        assertThatThrownBy(() -> RecordSchema.strictList(Node.class)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void enumNamesAreReadIgnoringCaseButAnUnknownNameStillFails() {
        assertThat(RecordJson.read("{\"city\":\"Pune\",\"kind\":\"a\"}", Address.class).kind()).isEqualTo(Kind.A);
        assertThat(RecordJson.read("{\"city\":\"Pune\",\"kind\":\"B\"}", Address.class).kind()).isEqualTo(Kind.B);
        assertThatThrownBy(() -> RecordJson.read("{\"city\":\"Pune\",\"kind\":\"C\"}", Address.class)).isInstanceOf(JsonReplyException.class);
    }

    @Test
    void aNestedReplyParsesIntoNestedRecords() {
        var c = RecordJson.read("{\"name\":\"Asha\",\"home\":{\"city\":\"Pune\",\"kind\":\"A\"},\"others\":[{\"city\":\"Goa\",\"kind\":\"b\"}]}", Customer.class);
        assertThat(c.home().city()).isEqualTo("Pune");
        assertThat(c.others()).extracting(Address::city).containsExactly("Goa");
    }

    @Test
    void anOptionalNestedRecordMayBeNullWhileAPlainOneStaysRequired() {
        var root = new tools.jackson.databind.json.JsonMapper().readTree(RecordSchema.strictOf(Person.class));
        var home = root.path("properties").path("home");
        assertThat(home.has("anyOf")).isTrue();                                                       // @MayBeAbsent: object or null
        assertThat(home.path("anyOf").get(0).path("type").asString()).isEqualTo("object");
        assertThat(home.path("anyOf").get(0).path("additionalProperties").asBoolean(true)).isFalse();
        assertThat(home.path("anyOf").get(1).path("type").asString()).isEqualTo("null");
        assertThat(root.path("properties").path("work").path("type").asString()).isEqualTo("object"); // not annotated: required object
        assertThat(RecordJson.read("{\"name\":\"A\",\"home\":null,\"work\":{\"city\":\"Pune\",\"kind\":\"A\"}}", Person.class).home()).isNull();
    }

    @Test
    void cacheControlIsSentOnlyWhenAsked() {
        client(1).send(new MessagesRequest("sys", List.of(new Turn("user", "hi")), 100, null, null, true));
        client(1).send(new MessagesRequest("sys", List.of(new Turn("user", "hi")), 100, null));
        var first = new tools.jackson.databind.json.JsonMapper().readTree(bodies.get(0));
        assertThat(first.path("cache_control").path("type").asString()).isEqualTo("ephemeral");
        assertThat(bodies.get(1)).doesNotContain("cache_control");
    }
}
