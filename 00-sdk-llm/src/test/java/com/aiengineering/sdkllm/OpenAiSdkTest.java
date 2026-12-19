package com.aiengineering.sdkllm;

import com.aiengineering.plainllm.LlmHttpException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The official OpenAI SDK against a fake server. No network, no real key. */
class OpenAiSdkTest {
    private HttpServer server;
    private final List<String> bodies = new ArrayList<>();
    private final List<String> auth = new ArrayList<>();
    private final List<String> paths = new ArrayList<>();
    private final AtomicInteger hits = new AtomicInteger();
    private volatile int status = 200;
    private volatile String reply;

    @BeforeEach
    void start() throws Exception {
        reply = "{\"id\":\"c1\",\"object\":\"chat.completion\",\"created\":1,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,\"finish_reason\":\"stop\","
                + "\"message\":{\"role\":\"assistant\",\"content\":\"Hi there\",\"refusal\":null},\"logprobs\":null}],"
                + "\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":4,\"total_tokens\":13}}";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            hits.incrementAndGet();
            paths.add(ex.getRequestURI().getPath());
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            auth.add(ex.getRequestHeaders().getFirst("authorization"));
            byte[] b = reply.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", "application/json");
            ex.sendResponseHeaders(status, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private OpenAiSdk sdk(String key, int retries) {
        return new OpenAiSdk(key, "gpt-test", "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(2), Duration.ofSeconds(5), retries, null);
    }

    @Test
    void sendBuildsTheTypedRequestAndReadsTextAndUsage() {
        var r = sdk("test-key-123", 0).send("hello", 0.7, 0.9);
        assertThat(r.text()).isEqualTo("Hi there");
        assertThat(r.inputTokens()).isEqualTo(9);
        assertThat(r.outputTokens()).isEqualTo(4);
        assertThat(r.stopReason()).isEqualTo("stop");
        assertThat(paths).containsExactly("/v1/chat/completions");
        assertThat(auth).containsExactly("Bearer test-key-123");
        assertThat(bodies.get(0)).contains("\"model\":\"gpt-test\"").contains("hello").contains("\"temperature\":0.7").contains("\"top_p\":0.9");
    }

    @Test
    void unsetSamplingIsLeftOut() {
        sdk("k-123456", 0).send("hi", null, null);
        assertThat(bodies.get(0)).doesNotContain("temperature").doesNotContain("top_p");
    }

    @Test
    void aClientErrorKeepsItsStatusIsScrubbedAndIsNotRetried() {
        status = 401;
        reply = "{\"error\":{\"message\":\"Incorrect API key provided: sk-proj-ABCDEFGH12345678\",\"type\":\"invalid_request_error\"}}";
        assertThatThrownBy(() -> sdk("k-123456", 2).send("hi", null, null)).isInstanceOfSatisfying(LlmHttpException.class, e -> {
            assertThat(e.status()).isEqualTo(401);
            assertThat(e.getMessage()).doesNotContain("ABCDEFGH12345678");
        });
        assertThat(hits.get()).isEqualTo(1);
    }

    @Test
    void aServerErrorIsRetriedBySdk() {
        status = 500;
        reply = "{\"error\":{\"message\":\"boom\"}}";
        assertThatThrownBy(() -> sdk("k-123456", 1).send("hi", null, null)).isInstanceOf(LlmHttpException.class);
        assertThat(hits.get()).as("one try plus one SDK retry").isEqualTo(2);
    }

    @Test
    void aMissingKeyFailsBeforeAnyCall() {
        assertThatThrownBy(() -> sdk("missing", 0).send("hi", null, null)).isInstanceOfSatisfying(LlmHttpException.class, e -> assertThat(e.status()).isEqualTo(401));
        assertThat(hits.get()).isZero();
    }

    @Test
    void streamDeliversEachPieceThenTheUsage() {
        reply = "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"Hel\"},\"finish_reason\":null}]}\n\n"
                + "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"lo\"},\"finish_reason\":null}]}\n\n"
                + "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
                + "data: {\"id\":\"c\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"gpt-test\",\"choices\":[],\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":2,\"total_tokens\":11}}\n\n"
                + "data: [DONE]\n\n";
        var pieces = new ArrayList<String>();
        var r = sdk("test-key-123", 0).stream("hello", null, null, pieces::add);
        assertThat(pieces).containsExactly("Hel", "lo");
        assertThat(r.text()).isEqualTo("Hello");
        assertThat(r.inputTokens()).isEqualTo(9);
        assertThat(r.outputTokens()).isEqualTo(2);
        assertThat(r.stopReason()).isEqualTo("stop");
        assertThat(bodies.get(0)).contains("\"include_usage\":true");
    }

    @Test
    void aGatewayIsTheSameSdkWithAnotherNameBaseUrlAndKey() {
        var gw = new OpenAiSdk("aicredits", "sk-live-abc123456789", "deepseek/x", "http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(2), Duration.ofSeconds(5), 0, null);
        assertThat(gw.send("hi", null, null).text()).isEqualTo("Hi there");
        assertThat(auth).containsExactly("Bearer sk-live-abc123456789");
        assertThat(bodies.get(0)).contains("\"model\":\"deepseek/x\"");
    }
}
