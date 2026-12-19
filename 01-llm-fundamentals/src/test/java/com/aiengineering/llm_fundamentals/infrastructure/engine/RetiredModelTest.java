package com.aiengineering.llm_fundamentals.infrastructure.engine;

import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.llm_fundamentals.domain.port.GatewayProviders;
import com.aiengineering.plainllm.engine.EngineSwitch;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.ObservationRegistry;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A provider that retires a model, played against a fake server: the old model answers 404 "does not exist", GET /v1/models lists the
 * replacements, and any other model answers normally. The same behaviour is required on all three engines, blocking and streamed.
 */
class RetiredModelTest {
    private HttpServer server;
    private final List<String> modelsAsked = new CopyOnWriteArrayList<>();
    private volatile int chatStatus = 404;               // what the retired model answers
    private volatile String chatError = "{\"error\":{\"message\":\"The model `acme-1-mini` does not exist or you do not have access to it.\",\"type\":\"invalid_request_error\",\"code\":\"model_not_found\"}}";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(GatewayConfig.class)
            .withBean(EngineSwitch.class, () -> new EngineSwitch(EngineSwitch.ALL, "plain"))
            .withBean(ObservationRegistry.class, ObservationRegistry::create);

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String reply;
            int status = 200;
            String type = "application/json";
            if (path.endsWith("/v1/models")) {
                reply = "{\"object\":\"list\",\"data\":[{\"id\":\"acme-1-mini\"},{\"id\":\"acme-1-mini-transcribe\"},{\"id\":\"acme-2-mini\"},{\"id\":\"acme-3-mini\"},{\"id\":\"acme-4-mini-2026-01-01\"}]}";
            } else {
                Matcher m = Pattern.compile("\"model\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
                String model = m.find() ? m.group(1) : "?";
                modelsAsked.add(model);
                boolean stream = body.contains("\"stream\":true");
                if (model.equals("acme-1-mini")) {
                    status = chatStatus;
                    reply = chatError;
                } else if (stream) {
                    type = "text/event-stream";
                    reply = "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"" + model + "\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Hi\"},\"finish_reason\":null}]}\n\n"
                            + "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"" + model + "\",\"choices\":[],\"usage\":{\"prompt_tokens\":4,\"completion_tokens\":1,\"total_tokens\":5}}\n\n"
                            + "data: [DONE]\n\n";
                } else {
                    reply = "{\"id\":\"c\",\"object\":\"chat.completion\",\"created\":1,\"model\":\"" + model + "\",\"choices\":[{\"index\":0,\"finish_reason\":\"stop\","
                            + "\"message\":{\"role\":\"assistant\",\"content\":\"Hi there\",\"refusal\":null},\"logprobs\":null}],"
                            + "\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":4,\"total_tokens\":13}}";
                }
            }
            byte[] b = reply.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", type);
            ex.sendResponseHeaders(status, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() { server.stop(0); }

    private ApplicationContextRunner gateway(String... extra) {
        var props = new ArrayList<>(List.of("lab.gateways.acme.api-key=a-key-123", "lab.gateways.acme.model=acme-1-mini",
                "lab.gateways.acme.base-url=http://127.0.0.1:" + server.getAddress().getPort(), "lab.gateways.acme.display-name=Acme"));
        props.addAll(List.of(extra));
        return runner.withPropertyValues(props.toArray(String[]::new));
    }

    @Test
    void aRetiredModelIsReplacedByTheNewestOfTheSameKindOnEveryEngine() {
        for (String engine : List.of("plain", "sdk", "springai")) {
            modelsAsked.clear();
            gateway().run(ctx -> {
                ctx.getBean(EngineSwitch.class).select(engine);
                var p = ctx.getBean(GatewayProviders.class).providers().get(0);
                assertThat(p.model()).as(engine + " before").isEqualTo("acme-1-mini");
                assertThat(p.call("hi").answer()).as(engine).isEqualTo("Hi there");
                assertThat(modelsAsked).as(engine + " asked").containsExactly("acme-1-mini", "acme-3-mini");   // one failed try, one retry on the successor
                assertThat(p.model()).isEqualTo("acme-3-mini");
                assertThat(p.configuredModel()).isEqualTo("acme-1-mini");
                assertThat(p.modelNotice()).contains("acme-1-mini").contains("acme-3-mini");
                // the replacement is remembered: later calls (on any engine) go straight to it
                modelsAsked.clear();
                ctx.getBean(EngineSwitch.class).select(engine.equals("plain") ? "sdk" : "plain");
                p.call("again");
                assertThat(modelsAsked).containsExactly("acme-3-mini");
            });
        }
    }

    @Test
    void aStreamIsRetriedBeforeItsFirstWordOnEveryEngine() {
        for (String engine : List.of("plain", "sdk", "springai")) {
            modelsAsked.clear();
            gateway().run(ctx -> {
                ctx.getBean(EngineSwitch.class).select(engine);
                var p = ctx.getBean(GatewayProviders.class).providers().get(0);
                var chunks = p.stream("hi").collectList().block();
                assertThat(chunks).as(engine).anyMatch(c -> c instanceof StreamChunk.Text t && t.text().equals("Hi"));
                assertThat(modelsAsked).as(engine).containsExactly("acme-1-mini", "acme-3-mini");
            });
        }
    }

    @Test
    void autoFallbackCanBeSwitchedOffAndTheProvidersErrorIsShownAsItIs() {
        gateway("lab.models.mode=off").run(ctx -> {
            var p = ctx.getBean(GatewayProviders.class).providers().get(0);
            assertThatThrownBy(() -> p.call("hi")).hasMessageContaining("does not exist");
            assertThat(p.model()).isEqualTo("acme-1-mini");
            assertThat(p.modelNotice()).isNull();
        });
    }

    @Test
    void anExplicitFallbackBeatsTheAutomaticPick() {
        gateway("lab.gateways.acme.fallbacks=acme-2-mini").run(ctx -> {
            var p = ctx.getBean(GatewayProviders.class).providers().get(0);
            assertThat(p.call("hi").answer()).isEqualTo("Hi there");
            assertThat(p.model()).isEqualTo("acme-2-mini");
        });
    }

    @Test
    void otherErrorsAreNeverAnExcuseToSwapModels() {
        chatStatus = 401;
        chatError = "{\"error\":{\"message\":\"Incorrect API key provided for model access\",\"code\":\"invalid_api_key\"}}";
        gateway().run(ctx -> {
            var p = ctx.getBean(GatewayProviders.class).providers().get(0);
            assertThatThrownBy(() -> p.call("hi")).isInstanceOf(RuntimeException.class);
            assertThat(p.model()).isEqualTo("acme-1-mini");
            assertThat(modelsAsked).containsExactly("acme-1-mini");           // no retry, no swap
        });
    }

    @Test
    void anyGatewayInConfigurationBecomesAProviderWithItsOwnName() {
        gateway("lab.gateways.second.api-key=k2-12345", "lab.gateways.second.model=m", "lab.gateways.second.base-url=http://127.0.0.1:1",
                "lab.gateways.keyless.api-key=", "lab.gateways.keyless.model=m", "lab.gateways.keyless.base-url=http://127.0.0.1:1")
                .run(ctx -> assertThat(ctx.getBean(GatewayProviders.class).providers()).extracting("id", "displayName")
                        .containsExactly(Tuple.tuple("acme", "Acme"), Tuple.tuple("second", "second")));
    }
}
