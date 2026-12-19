package com.aiengineering.llm_fundamentals.infrastructure.engine;

import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.llm_fundamentals.domain.port.ChatProvider;
import com.aiengineering.llm_fundamentals.domain.port.GatewayProviders;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The OpenCode and AICredits gateways, wired for real (Spring context, real config class) against a fake OpenAI-style server:
 * absent without a key, present with one, and answering on every engine through the same switch.
 * All three engines are checked, including Spring AI, which builds its own URL from the base URL.
 */
class GatewayConfigTest {
    private HttpServer server;
    private final List<String> auth = new ArrayList<>();
    private final List<String> bodies = new ArrayList<>();
    private final List<String> paths = new ArrayList<>();
    private final List<String> sessions = new ArrayList<>();

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(GatewayConfig.class)
            .withBean(EngineSwitch.class, () -> new EngineSwitch(EngineSwitch.ALL, "plain"))
            .withBean(ObservationRegistry.class, ObservationRegistry::create);

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            paths.add(ex.getRequestURI().getPath());
            auth.add(ex.getRequestHeaders().getFirst("authorization"));
            sessions.add(String.valueOf(ex.getRequestHeaders().getFirst("x-opencode-session")));
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            boolean stream = bodies.get(bodies.size() - 1).contains("\"stream\":true");
            String reply = stream
                    ? "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"m\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Hi\"},\"finish_reason\":null}]}\n\n"
                    + "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"m\",\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
                    + "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"m\",\"choices\":[],\"usage\":{\"prompt_tokens\":4,\"completion_tokens\":1,\"total_tokens\":5}}\n\n"
                    + "data: [DONE]\n\n"
                    : "{\"id\":\"c\",\"object\":\"chat.completion\",\"created\":1,\"model\":\"m\",\"choices\":[{\"index\":0,\"finish_reason\":\"stop\","
                    + "\"message\":{\"role\":\"assistant\",\"content\":\"Hi there\",\"refusal\":null},\"logprobs\":null}],"
                    + "\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":4,\"total_tokens\":13}}";
            byte[] b = reply.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", stream ? "text/event-stream" : "application/json");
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

    @Test
    void aGatewayWithoutAKeyDoesNotExist() {
        runner.withPropertyValues("lab.gateways.opencode.api-key=", "lab.gateways.aicredits.api-key=   ")
                .run(ctx -> assertThat(ctx.getBean(GatewayProviders.class).providers()).isEmpty());
    }

    @Test
    void aGatewayWithAKeyIsAProviderThatFollowsTheEngineSwitch() {
        runner.withPropertyValues("lab.gateways.opencode.api-key=oc_sk_test123456", "lab.gateways.opencode.model=kimi-k3",
                        "lab.gateways.opencode.base-url=" + url())
                .run(ctx -> {
                    assertThat(ctx.getBean(GatewayProviders.class).providers()).hasSize(1);
                    ChatProvider gw = ctx.getBean(GatewayProviders.class).providers().get(0);
                    assertThat(gw.id()).isEqualTo("opencode");
                    assertThat(gw.displayName()).isEqualTo("OpenCode");
                    assertThat(gw.model()).isEqualTo("kimi-k3");

                    assertThat(gw.call("hello").answer()).isEqualTo("Hi there");                       // plain engine (the switch's start value)
                    assertThat(gw.stream("hello").collectList().block()).containsExactly(new StreamChunk.Text("Hi"), new StreamChunk.Usage(4, 1));

                    ctx.getBean(EngineSwitch.class).select("sdk");                                       // same bean, other engine, no restart
                    assertThat(gw.call("hello").answer()).isEqualTo("Hi there");
                    assertThat(gw.stream("hello").collectList().block()).containsExactly(new StreamChunk.Text("Hi"), new StreamChunk.Usage(4, 1));

                    ctx.getBean(EngineSwitch.class).select("springai");                                  // Spring AI builds its own URL: it must land on the same path
                    assertThat(gw.call("hello").answer()).isEqualTo("Hi there");
                    assertThat(gw.stream("hello").collectList().block()).containsExactly(new StreamChunk.Text("Hi"), new StreamChunk.Usage(4, 1));

                    assertThat(paths).hasSize(6).containsOnly("/v1/chat/completions");
                    assertThat(auth).containsOnly("Bearer oc_sk_test123456");
                    assertThat(bodies).allSatisfy(b -> assertThat(b).contains("\"model\":\"kimi-k3\""));
                });
    }

    @Test
    void bothGatewaysCanBeOnAtOnce() {
        runner.withPropertyValues("lab.gateways.opencode.api-key=a-key-123", "lab.gateways.opencode.model=m1", "lab.gateways.opencode.base-url=" + url(),
                        "lab.gateways.aicredits.api-key=b-key-123", "lab.gateways.aicredits.model=m2", "lab.gateways.aicredits.base-url=" + url())
                .run(ctx -> assertThat(ctx.getBean(GatewayProviders.class).providers()).extracting(ChatProvider::id).containsExactlyInAnyOrder("opencode", "aicredits"));
    }

    @Test
    void openCodeSendsOneSessionIdOnEveryEngineAndAICreditsSendsNone() {
        runner.withPropertyValues("lab.gateways.opencode.api-key=a-key-123", "lab.gateways.opencode.model=m1", "lab.gateways.opencode.base-url=" + url(),
                        "lab.gateways.aicredits.api-key=b-key-123", "lab.gateways.aicredits.model=m2", "lab.gateways.aicredits.base-url=" + url())
                .run(ctx -> {
                    var providers = ctx.getBean(GatewayProviders.class).providers().stream().collect(Collectors.toMap(ChatProvider::id, p -> p));
                    for (String engine : List.of("plain", "sdk", "springai")) {
                        ctx.getBean(EngineSwitch.class).select(engine);
                        sessions.clear();
                        providers.get("opencode").call("hi");
                        assertThat(sessions).as("opencode on " + engine).hasSize(1).allSatisfy(s -> assertThat(s).startsWith("ses_"));
                        sessions.clear();
                        providers.get("aicredits").call("hi");
                        assertThat(sessions).as("aicredits on " + engine).containsExactly("null");
                    }
                });
    }

    @Test
    void theSessionIdCanBeSetFromConfiguration() {
        runner.withPropertyValues("lab.gateways.opencode.api-key=a-key-123", "lab.gateways.opencode.model=m1", "lab.gateways.opencode.base-url=" + url(),
                        "lab.gateways.opencode.session-id=ses_mine")
                .run(ctx -> {
                    ctx.getBean(GatewayProviders.class).providers().get(0).call("hi");
                    assertThat(sessions).containsExactly("ses_mine");
                });
    }
}
