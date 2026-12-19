package com.aiengineering.plainllm;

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

/** The plain OpenAI client against a fake server. No network, no real key. */
class OpenAiChatCompletionsTest {
    private HttpServer server;
    private final List<String> bodies = new ArrayList<>();
    private final List<String> auth = new ArrayList<>();
    private final List<String> paths = new ArrayList<>();
    private final AtomicInteger hits = new AtomicInteger();
    private volatile int status = 200;
    private volatile String reply = "{\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":\"Hi there\"},\"finish_reason\":\"stop\"}],"
            + "\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":4,\"total_tokens\":13}}";

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            hits.incrementAndGet();
            paths.add(ex.getRequestURI().getPath());
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            auth.add(ex.getRequestHeaders().getFirst("authorization"));
            byte[] b = reply.getBytes(StandardCharsets.UTF_8);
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

    private OpenAiChatCompletions client(String key, int attempts) {
        return new OpenAiChatCompletions(key, "gpt-test", "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofSeconds(2), Duration.ofSeconds(5), attempts, 1, null);
    }

    @Test
    void sendsTheChatCompletionRequestAndReadsTextAndUsage() {
        Reply r = client("test-key-123", 1).send("hello", 0.7, 0.9);
        assertThat(r).isEqualTo(new Reply("Hi there", 9, 4, "stop"));
        assertThat(paths).containsExactly("/v1/chat/completions");
        assertThat(auth).containsExactly("Bearer test-key-123");
        assertThat(bodies.get(0)).contains("\"model\":\"gpt-test\"").contains("\"content\":\"hello\"").contains("\"temperature\":0.7").contains("\"top_p\":0.9");
    }

    @Test
    void unsetSamplingIsLeftOutSoTheProviderDefaultApplies() {
        client("k-123456", 1).send("hi", null, null);
        assertThat(bodies.get(0)).doesNotContain("temperature").doesNotContain("top_p");
    }

    @Test
    void aClientErrorIsReportedScrubbedAndNeverRetried() {
        status = 401;
        reply = "{\"error\":{\"message\":\"Incorrect API key provided: sk-proj-ABCDEFGH12345678\"}}";
        assertThatThrownBy(() -> client("k-123456", 3).send("hi", null, null)).isInstanceOfSatisfying(LlmHttpException.class, e -> {
            assertThat(e.status()).isEqualTo(401);
            assertThat(e.getMessage()).doesNotContain("ABCDEFGH12345678");
        });
        assertThat(hits.get()).isEqualTo(1);
    }

    @Test
    void aServerErrorIsRetriedUpToTheAttemptLimit() {
        status = 503;
        reply = "{\"error\":{\"message\":\"overloaded\"}}";
        assertThatThrownBy(() -> client("k-123456", 3).send("hi", null, null)).isInstanceOf(LlmHttpException.class).hasMessageContaining("overloaded");
        assertThat(hits.get()).isEqualTo(3);
    }

    @Test
    void aMissingKeyFailsBeforeAnyCall() {
        assertThatThrownBy(() -> client("missing", 1).send("hi", null, null)).isInstanceOfSatisfying(LlmHttpException.class, e -> assertThat(e.status()).isEqualTo(401));
        assertThat(hits.get()).isZero();
    }

    private static final String SSE = "data: {\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"content\":\"Hel\"}}]}\n\n"
            + "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"lo\"}}]}\n\n"
            + "data: {\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
            + "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":2,\"total_tokens\":11}}\n\n"
            + "data: [DONE]\n\n";

    @Test
    void streamDeliversEachPieceThenReportsTheUsageAndAsksTheServerForIt() {
        reply = SSE;
        var pieces = new ArrayList<String>();
        Reply r = client("test-key-123", 1).stream("hello", null, null, pieces::add);
        assertThat(pieces).containsExactly("Hel", "lo");
        assertThat(r).isEqualTo(new Reply("Hello", 9, 2, "stop"));
        assertThat(bodies.get(0)).contains("\"stream\":true").contains("\"include_usage\":true");
    }

    @Test
    void aStreamThatFailsBeforeItStartsKeepsItsStatusAndHidesTheKey() {
        status = 402;
        reply = "{\"error\":{\"message\":\"Insufficient Balance for key oc_sk_1a2b3c4d5e6f7788\"}}";
        assertThatThrownBy(() -> client("k-123456", 1).stream("hi", null, null, x -> { })).isInstanceOfSatisfying(LlmHttpException.class, e -> {
            assertThat(e.status()).isEqualTo(402);
            assertThat(e.getMessage()).contains("Insufficient Balance").doesNotContain("1a2b3c4d5e6f7788");
        });
    }

    @Test
    void aGatewayIsTheSameClientWithAnotherNameBaseUrlAndKey() {
        var gw = new OpenAiChatCompletions("opencode", "oc_sk_abc123456789", "kimi-k3", "http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, null);
        assertThat(gw.send("hi", null, null).text()).isEqualTo("Hi there");
        assertThat(auth).containsExactly("Bearer oc_sk_abc123456789");
        assertThat(bodies.get(0)).contains("\"model\":\"kimi-k3\"");
    }
}
