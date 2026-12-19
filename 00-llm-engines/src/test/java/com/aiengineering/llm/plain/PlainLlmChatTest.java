package com.aiengineering.llm.plain;

import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.Msg;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.plainllm.AnthropicMessages;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The plain-Java engine behind the {@code LlmChat} port, against a fake Anthropic server. No key, no network, no Spring AI. */
class PlainLlmChatTest {
    HttpServer server;
    final List<String> bodies = new ArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body);
            boolean stream = body.contains("\"stream\":true");
            String out = stream
                    ? "data: {\"type\":\"message_start\",\"message\":{\"usage\":{\"input_tokens\":5}}}\n\n"
                      + "data: {\"type\":\"content_block_delta\",\"delta\":{\"text\":\"Hi\"}}\n\n"
                      + "data: {\"type\":\"content_block_delta\",\"delta\":{\"text\":\" there\"}}\n\n"
                      + "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":2}}\n\n"
                    : "{\"content\":[{\"type\":\"text\",\"text\":\"Hello\"}],\"usage\":{\"input_tokens\":9,\"output_tokens\":4},\"stop_reason\":\"end_turn\"}";
            byte[] b = out.getBytes(StandardCharsets.UTF_8);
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

    private PlainLlmChat chat() {
        var client = new AnthropicMessages("k", "claude-test", "http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(2), Duration.ofSeconds(5), 1, 1, null);
        return new PlainLlmChat(client, 777);
    }

    @Test
    void completeMapsTheRequestAndTheOutcome() {
        var out = chat().complete(new ChatRequest("sys", List.of(new Msg("user", "hi")), null, 0.3));
        assertEquals("Hello", out.answer());
        assertEquals(9L, out.inputTokens());
        assertEquals(4L, out.outputTokens());
        assertEquals("end_turn", out.finishReason());
        assertTrue(bodies.get(0).contains("\"max_tokens\":777"), "falls back to the configured cap");
        assertTrue(bodies.get(0).contains("\"temperature\":0.3"));
        assertTrue(bodies.get(0).contains("\"system\":\"sys\""));
    }

    @Test
    void streamEmitsTextThenOneUsageChunk() {
        List<StreamChunk> chunks = chat().stream("sys", "hi").collectList().block(Duration.ofSeconds(5));
        assertEquals(3, chunks.size());
        assertEquals(new StreamChunk.Text("Hi"), chunks.get(0));
        assertEquals(new StreamChunk.Text(" there"), chunks.get(1));
        assertEquals(new StreamChunk.Usage(5, 2), chunks.get(2));
    }

    @Test
    void anUpstreamFailureSurfacesAsAnErrorSignalOnTheStream() {
        var dead = new PlainLlmChat(new AnthropicMessages("k", "m", "http://127.0.0.1:1", Duration.ofMillis(300), Duration.ofSeconds(1), 1, 1, null), 10);
        try {
            dead.stream(null, "hi").collectList().block(Duration.ofSeconds(5));
            throw new AssertionError("expected an error");
        } catch (RuntimeException e) {
            assertTrue(e.getMessage().contains("did not answer"), e.getMessage());
        }
    }

    @Test
    void theProviderNameSaysItIsPlain() {
        assertTrue(chat().activeProvider().startsWith("plain-java"));
    }

    @Test
    void severalMessagesKeepTheirRolesAndTheDefaultTokenCapApplies() {
        var out = chat().complete(new ChatRequest("classify", List.of(new Msg("user", "a"), new Msg("assistant", "OTHER"), new Msg("user", "b")), null));
        assertEquals("Hello", out.answer());
        String body = bodies.get(0);
        assertTrue(body.contains("\"max_tokens\":777") && body.contains("\"system\":\"classify\"") && body.contains("{\"role\":\"assistant\",\"content\":\"OTHER\"}"));
    }
}
