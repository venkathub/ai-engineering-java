package com.aiengineering.llm.chat;

import com.aiengineering.llm.plain.PlainOpenAiChat;
import com.aiengineering.llm.sdk.SdkOpenAiChat;
import com.aiengineering.llm.springai.SpringAiOpenAiChat;
import com.aiengineering.plainllm.OpenAiChatCompletions;
import com.aiengineering.sdkllm.OpenAiSdk;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OpenAI as a second provider, on all three engines, against a fake OpenAI server that records each request. No key, no network.
 * Checks what differs from Claude: the schema travels as {@code response_format: json_schema (strict)}, the system text is a {@code system} message,
 * a refusal comes in {@code message.refusal}, and {@code prompt_tokens} INCLUDES the cached tokens (so each adapter must subtract them).
 */
class OpenAiStructuredOutputTest {
    static final String SCHEMA = "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\"}},\"required\":[\"label\"],\"additionalProperties\":false}";
    static final JsonMapper JSON = new JsonMapper();

    HttpServer server;
    final List<String> bodies = new ArrayList<>();
    volatile boolean refuse;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        // The OpenAI clients differ on whether the base URL already carries /v1: serve both paths.
        server.createContext("/v1/chat/completions", this::answer);
        server.createContext("/chat/completions", this::answer);
        server.start();
    }

    private void answer(HttpExchange ex) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        bodies.add(body);
        boolean stream = JSON.readTree(body).path("stream").asBoolean(false);
        String out;
        if (stream) {
            ex.getResponseHeaders().add("content-type", "text/event-stream");
            out = chunk("{\"role\":\"assistant\",\"content\":\"\"}", null, null)
                    + chunk("{\"content\":\"{\\\"label\\\":\"}", null, null)
                    + chunk("{\"content\":\"\\\"BILLING\\\"}\"}", null, null)
                    + chunk("{}", "stop", null)
                    + "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"gpt-test\",\"choices\":[],\"usage\":{\"prompt_tokens\":1500,"
                    + "\"completion_tokens\":5,\"total_tokens\":1505,\"prompt_tokens_details\":{\"cached_tokens\":1200}}}\n\n"
                    + "data: [DONE]\n\n";
        } else {
            ex.getResponseHeaders().add("content-type", "application/json");
            String message = refuse
                    ? "{\"role\":\"assistant\",\"content\":null,\"refusal\":\"I can't help with that.\"}"
                    : "{\"role\":\"assistant\",\"content\":\"{\\\"label\\\":\\\"BILLING\\\"}\",\"refusal\":null}";
            out = "{\"id\":\"c1\",\"object\":\"chat.completion\",\"created\":1,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,\"message\":" + message
                    + ",\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":1500,\"completion_tokens\":5,\"total_tokens\":1505,"
                    + "\"prompt_tokens_details\":{\"cached_tokens\":1200}}}";
        }
        byte[] b = out.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(200, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    private static String chunk(String delta, String finish, String usage) {
        return "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,\"delta\":" + delta
                + ",\"finish_reason\":" + (finish == null ? "null" : "\"" + finish + "\"") + "}]}\n\n";
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private List<OpenAiChat> engines() {
        var plain = new PlainOpenAiChat(new OpenAiChatCompletions("k", "gpt-test", url(), Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, null));
        var sdk = new SdkOpenAiChat(new OpenAiSdk("k", "gpt-test", url(), Duration.ofSeconds(2), Duration.ofSeconds(5), 0, null));
        var spring = new SpringAiOpenAiChat("k", "gpt-test", url(), 5000, 1, io.micrometer.observation.ObservationRegistry.NOOP);
        return List.of(plain, sdk, spring);
    }

    private static String name(OpenAiChat e) {
        return e.getClass().getSimpleName();
    }

    private JsonNode last() {
        return JSON.readTree(bodies.get(bodies.size() - 1));
    }

    @Test
    void theSchemaTravelsAsAStrictResponseFormatAndTheSystemTextAsASystemMessage() {
        for (OpenAiChat e : engines()) {
            var out = e.complete(new ChatRequest("be brief", List.of(new Msg("user", "charged twice")), 200).withSchema(SCHEMA));
            JsonNode body = last();
            JsonNode format = body.path("response_format");
            assertThat(format.path("type").asString()).as(name(e)).isEqualTo("json_schema");
            assertThat(format.path("json_schema").path("strict").asBoolean()).as(name(e)).isTrue();
            assertThat(format.path("json_schema").path("schema").path("additionalProperties").asBoolean(true)).as(name(e)).isFalse();
            assertThat(body.path("messages").path(0).path("role").asString()).as(name(e)).isEqualTo("system");
            assertThat(body.path("messages").path(0).path("content").asString()).as(name(e)).isEqualTo("be brief");
            assertThat(body.path("messages").path(1).path("role").asString()).as(name(e)).isEqualTo("user");
            assertThat(out.answer()).as(name(e)).isEqualTo("{\"label\":\"BILLING\"}");
        }
    }

    @Test
    void withoutASchemaNoResponseFormatIsSent() {
        for (OpenAiChat e : engines()) {
            e.complete(new ChatRequest("s", List.of(new Msg("user", "hi")), 50));
            assertThat(last().has("response_format")).as(name(e)).isFalse();
        }
    }

    @Test
    void inputTokensExcludeTheCachedOnesOnEveryEngine() {
        for (OpenAiChat e : engines()) {
            var out = e.complete(new ChatRequest("s", List.of(new Msg("user", "hi")), 50));
            assertThat(out.inputTokens()).as(name(e) + ": 1500 prompt tokens - 1200 cached").isEqualTo(300L);
            assertThat(out.cacheReadTokens()).as(name(e)).isEqualTo(1200L);
            assertThat(out.outputTokens()).as(name(e)).isEqualTo(5L);
        }
    }

    @Test
    void aRefusalComesBackAsEmptyTextNotAsAnAnswer() {
        refuse = true;
        for (OpenAiChat e : engines()) {
            var out = e.complete(new ChatRequest("s", List.of(new Msg("user", "hi")), 50).withSchema(SCHEMA));
            assertThat(out.answer() == null ? "" : out.answer()).as(name(e)).isEmpty();
            if (!(e instanceof SpringAiOpenAiChat)) assertThat(out.finishReason()).as(name(e)).isEqualTo("refusal");   // Spring AI does not surface the refusal field: empty text is its signal
        }
    }

    @Test
    void everyEngineStreamsTheSchemaThenReportsUncachedUsageAndTheStopReason() {
        for (OpenAiChat e : engines()) {
            List<StreamChunk> chunks = e.stream(new ChatRequest("s", List.of(new Msg("user", "hi")), 50).withSchema(SCHEMA)).collectList().block(Duration.ofSeconds(10));
            JsonNode body = last();
            assertThat(body.path("stream").asBoolean()).as(name(e)).isTrue();
            assertThat(body.path("response_format").path("type").asString()).as(name(e)).isEqualTo("json_schema");
            String text = chunks.stream().filter(c -> c instanceof StreamChunk.Text).map(c -> ((StreamChunk.Text) c).text()).reduce("", String::concat);
            assertThat(text).as(name(e)).isEqualTo("{\"label\":\"BILLING\"}");
            assertThat(chunks.stream().filter(c -> c instanceof StreamChunk.Text)).as(name(e) + " streams in more than one piece").hasSizeGreaterThan(1);
            assertThat(chunks).as(name(e)).anySatisfy(c -> assertThat(c).isInstanceOfSatisfying(StreamChunk.Usage.class, u -> assertThat(u.in()).isEqualTo(300L)));
            assertThat(chunks).as(name(e)).anySatisfy(c -> assertThat(c).isInstanceOfSatisfying(StreamChunk.Stop.class, s -> assertThat(s.reason()).isEqualToIgnoringCase("stop")));
        }
    }

    @Test
    void theProviderSwitchSendsCallsToTheChosenProviderOnly() {
        var sw = new ProviderSwitch(List.of(ProviderSwitch.ANTHROPIC, ProviderSwitch.OPENAI));
        var openai = new OpenAiLlmChat(engines().get(0));
        LlmChat claude = req -> new ChatOutcome("from claude", 1L, 1L, "end_turn");
        var chat = new ProviderLlmChat(sw, claude, openai);
        var req = new ChatRequest("s", List.of(new Msg("user", "hi")), 50);
        assertThat(chat.complete(req).answer()).isEqualTo("from claude");
        sw.select(ProviderSwitch.OPENAI);
        assertThat(chat.complete(req).answer()).contains("BILLING");
        assertThat(chat.activeProvider()).isEqualTo("openai");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> sw.select("gemini")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("provider must be one of");
    }

    @Test
    void anyNumberOfOtherProvidersCanBeSwitchedBetweenByTheirOwnId() {
        var sw = new ProviderSwitch(List.of(ProviderSwitch.ANTHROPIC, ProviderSwitch.OPENAI, "opencode"), java.util.Map.of("opencode", "OpenCode"));
        LlmChat claude = req -> new ChatOutcome("from claude", 1L, 1L, "end_turn");
        LlmChat gateway = new LlmChat() {
            @Override public ChatOutcome complete(ChatRequest r) { return new ChatOutcome("from gateway", 1L, 1L, "stop"); }
            @Override public String activeProvider() { return "opencode"; }
        };
        var chat = new ProviderLlmChat(sw, claude, java.util.Map.of("opencode", gateway));
        var req = new ChatRequest("s", List.of(new Msg("user", "hi")), 50);
        assertThat(sw.labels()).containsEntry("opencode", "OpenCode").containsEntry("anthropic", "Claude").containsEntry("openai", "OpenAI");
        sw.select("opencode");
        assertThat(chat.complete(req).answer()).isEqualTo("from gateway");
        assertThat(chat.activeProvider()).isEqualTo("opencode");
        sw.select(ProviderSwitch.ANTHROPIC);
        assertThat(chat.complete(req).answer()).isEqualTo("from claude");
        assertThat(new OpenAiLlmChat(engines().get(0), "aicredits").activeProvider()).isEqualTo("aicredits");
    }
}
