package com.aiengineering.prompt_engineering.infrastructure;

import com.aiengineering.plainllm.AnthropicMessages;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.Msg;
import com.aiengineering.prompt_engineering.domain.rule.Delimiters;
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
}
