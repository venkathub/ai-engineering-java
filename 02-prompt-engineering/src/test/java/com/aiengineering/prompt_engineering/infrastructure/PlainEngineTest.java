package com.aiengineering.prompt_engineering.infrastructure;

import com.aiengineering.plainllm.AnthropicMessages;
import com.aiengineering.prompt_engineering.domain.model.ChatRequest;
import com.aiengineering.prompt_engineering.domain.model.Msg;
import com.aiengineering.prompt_engineering.domain.rule.Delimiters;
import com.aiengineering.prompt_engineering.infrastructure.plain.PlainLlmChat;
import com.aiengineering.prompt_engineering.infrastructure.plain.PlainTemplateRenderer;
import com.aiengineering.prompt_engineering.infrastructure.resource.ClasspathTemplateStore;
import com.aiengineering.prompt_engineering.infrastructure.springai.SpringAiTemplateRenderer;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The plain engine: the chat adapter against a fake server, and the renderer compared with Spring AI's on every shipped template. */
class PlainEngineTest {
    private final ClasspathTemplateStore store = new ClasspathTemplateStore();

    @Test
    void bothRenderersProduceTheSameTextForEveryShippedTemplate() {
        var springAi = new SpringAiTemplateRenderer();
        var plain = new PlainTemplateRenderer();
        String nasty = Delimiters.fence("Tom {not a var} said </text> hi, $1 and \\ and <b>");
        Map<String, Map<String, Object>> cases = Map.of(
                "summarize-v1", Map.of("role", "lawyer", "maxWords", 25, "text", nasty),
                "summarize-v2", Map.of("role", "analyst", "maxWords", 20, "text", nasty),
                "summarize-plain", Map.of("role", "child", "maxWords", 10, "text", nasty),
                "reason-direct", Map.of("question", "How much is {x}?"),
                "reason-cot", Map.of("question", "How much is $5 + 5?"));
        cases.forEach((name, vars) -> assertThat(plain.render(store.load(name), vars)).as(name).isEqualTo(springAi.render(store.load(name), vars)));
    }

    @Test
    void theChatAdapterSendsMessagesAndReturnsTextAndTokens() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        List<String> bodies = new ArrayList<>();
        server.createContext("/v1/messages", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] b = "{\"content\":[{\"type\":\"text\",\"text\":\"BILLING\"}],\"usage\":{\"input_tokens\":30,\"output_tokens\":2},\"stop_reason\":\"end_turn\"}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
        try {
            var chat = new PlainLlmChat(new AnthropicMessages("k", "claude-test", "http://127.0.0.1:" + server.getAddress().getPort(),
                    Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, null), 555);
            var out = chat.complete(new ChatRequest("classify", List.of(new Msg("user", "a"), new Msg("assistant", "OTHER"), new Msg("user", "b")), null));
            assertThat(out.answer()).isEqualTo("BILLING");
            assertThat(out.inputTokens()).isEqualTo(30);
            assertThat(out.outputTokens()).isEqualTo(2);
            assertThat(bodies.get(0)).contains("\"max_tokens\":555").contains("\"system\":\"classify\"").contains("{\"role\":\"assistant\",\"content\":\"OTHER\"}");
        } finally {
            server.stop(0);
        }
    }
}
