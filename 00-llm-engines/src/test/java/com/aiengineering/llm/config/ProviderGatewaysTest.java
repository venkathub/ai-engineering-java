package com.aiengineering.llm.config;

import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.chat.ProviderSwitch;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.aiengineering.providers.ProviderCatalog;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The OpenAI-compatible gateways (OpenCode, AICredits) as choices in the provider switch of modules 02 and 03: a gateway with a key shows up, one without
 * does not, a switch to it really sends the call there (path, key, session header, model), and Claude stays the default. A fake server stands in for the
 * gateway, so nothing leaves the machine.
 */
class ProviderGatewaysTest {
    HttpServer server;
    final List<Map<String, String>> seen = new CopyOnWriteArrayList<>();
    final List<String> bodies = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            seen.add(Map.of("path", ex.getRequestURI().getPath(),
                    "auth", String.valueOf(ex.getRequestHeaders().getFirst("Authorization")),
                    "session", String.valueOf(ex.getRequestHeaders().getFirst(ProviderCatalog.find("opencode").sessionHeader()))));
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] b = ("{\"id\":\"c\",\"object\":\"chat.completion\",\"model\":\"gw-model\",\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"pong from gateway\"},"
                    + "\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":2,\"total_tokens\":5}}").getBytes(StandardCharsets.UTF_8);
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

    /** The module's real auto-configuration; only Spring AI's own chat beans are faked. Both default gateways start with no key, whatever the machine's environment holds. */
    private ApplicationContextRunner app(String... extra) {
        List<String> props = new ArrayList<>(List.of("spring.ai.anthropic.chat.options.model=claude-test", "spring.ai.anthropic.api-key=test-key", "lab.openai-model=gpt-test",
                "lab.gateways.opencode.api-key=", "lab.gateways.aicredits.api-key=", "app.llm.engine=plain"));
        props.addAll(List.of(extra));
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(LlmEnginesAutoConfiguration.class, RestClientAutoConfiguration.class))
                .withBean(ObservationRegistry.class, ObservationRegistry::create)
                .withBean(ChatModel.class, () -> Mockito.mock(AnthropicChatModel.class))
                .withBean(ChatClient.Builder.class, () -> ChatClient.builder(Mockito.mock(ChatModel.class)))
                .withPropertyValues(props.toArray(String[]::new));
    }

    @Test
    void aGatewayWithAKeyIsOfferedAndOneWithoutIsNot() {
        app("lab.provider-switch.gateways=true", "lab.gateways.opencode.api-key=k1", "lab.gateways.opencode.base-url=" + url()).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var sw = ctx.getBean(ProviderSwitch.class);
            assertThat(sw.available()).containsExactly("anthropic", "openai", "opencode");   // aicredits has no key here: not on offer
            assertThat(sw.labels()).containsEntry("opencode", "OpenCode").containsEntry("anthropic", "Claude").containsEntry("openai", "OpenAI");
            assertThat(sw.current()).as("Claude stays the default").isEqualTo("anthropic");
        });
    }

    @Test
    void nothingIsOfferedUnlessTheAppAsksForGateways() {
        app("lab.gateways.opencode.api-key=k1", "lab.gateways.opencode.base-url=" + url())   // key present, flag absent: module 01's situation
                .run(ctx -> assertThat(ctx.getBean(ProviderSwitch.class).available()).containsExactly("anthropic", "openai"));
    }

    @Test
    void aGatewayWithAKeyButNoModelOrAddressIsSkippedNotBroken() {
        app("lab.provider-switch.gateways=true", "lab.gateways.groq.api-key=k1", "lab.gateways.groq.model=")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getBean(ProviderSwitch.class).available()).doesNotContain("groq");
                });
    }

    @Test
    void anyNewGatewayIsOnlyConfiguration() {
        app("lab.provider-switch.gateways=true", "lab.gateways.groq.api-key=k1", "lab.gateways.groq.base-url=" + url(), "lab.gateways.groq.model=llama-x", "lab.gateways.groq.display-name=Groq fast")
                .run(ctx -> assertThat(ctx.getBean(ProviderSwitch.class).labels()).containsEntry("groq", "Groq fast"));
    }

    @Test
    void switchingToTheGatewaySendsTheCallThereWithItsKeySessionHeaderAndModel() {
        app("lab.provider-switch.gateways=true", "lab.gateways.opencode.api-key=k1", "lab.gateways.opencode.base-url=" + url(), "lab.gateways.opencode.model=gw-model").run(ctx -> {
            var sw = ctx.getBean(ProviderSwitch.class);
            var chat = ctx.getBean(LlmChat.class);
            sw.select("opencode");
            var out = chat.complete(ChatRequest.ofUser("be brief", "ping"));

            assertThat(out.answer()).isEqualTo("pong from gateway");
            assertThat(out.inputTokens()).isEqualTo(3L);
            assertThat(chat.activeProvider()).as("the journal and the page name the gateway, not 'openai'").isEqualTo("opencode");
            assertThat(seen).hasSize(1);
            assertThat(seen.get(0).get("path")).isEqualTo("/v1/chat/completions");
            assertThat(seen.get(0).get("auth")).isEqualTo("Bearer k1");
            assertThat(seen.get(0).get("session")).as("OpenCode wants a stable id per conversation").startsWith("ses_lab");
            assertThat(bodies.get(0)).contains("\"model\":\"gw-model\"").contains("ping");
        });
    }

    @Test
    void everyEngineReachesTheGatewayAndAnUnknownProviderIsRefused() {
        app("lab.provider-switch.gateways=true", "lab.gateways.opencode.api-key=k1", "lab.gateways.opencode.base-url=" + url(), "lab.gateways.opencode.model=gw-model").run(ctx -> {
            var sw = ctx.getBean(ProviderSwitch.class);
            var engines = ctx.getBean(EngineSwitch.class);
            var chat = ctx.getBean(LlmChat.class);
            sw.select("opencode");
            for (String engine : EngineSwitch.ALL) {
                engines.select(engine);
                assertThat(chat.complete(ChatRequest.ofUser(null, "ping")).answer()).as(engine).isEqualTo("pong from gateway");
            }
            assertThat(seen).hasSize(EngineSwitch.ALL.size());
            assertThatThrownBy(() -> sw.select("gemini")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("provider must be one of");
        });
    }
}
