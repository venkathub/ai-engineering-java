package com.aiengineering.plainllm;

import java.util.function.Supplier;
import com.aiengineering.providers.ProviderCatalog;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Anthropic's Messages API over the JDK {@link HttpClient}, with no framework.
 * <ul>
 *   <li><b>What</b>: {@link #send} (one reply) and {@link #stream} (pieces as they arrive). Both report token usage.</li>
 *   <li><b>Why</b>: shows exactly what a Spring AI {@code ChatClient} does underneath: build JSON, POST it, read {@code content[].text} and {@code usage}.</li>
 *   <li><b>How</b>: {@code POST /v1/messages} with headers {@code x-api-key} and {@code anthropic-version}. Streaming reads Server-Sent Events:
 *       {@code message_start} (input tokens), {@code content_block_delta} (text), {@code message_delta} (output tokens, stop reason).</li>
 *   <li><b>Resilience</b>: connect and read timeouts; up to {@code maxAttempts} tries on 408, 429, 5xx, 529 and network errors, with doubling pauses.
 *       A 4xx such as "temperature is deprecated" is a real answer and is never retried. Streams are not retried once text has started.</li>
 *   <li><b>Secrets</b>: the key lives only in a header. It is never logged, and error text is scrubbed of key-like strings.</li>
 *   <li><b>Tracing</b>: when an {@link ObservationRegistry} is given, each call is an observation named like Spring AI's
 *       ({@code gen_ai.client.operation}), so the lab page shows it too.</li>
 * </ul>
 */
public class AnthropicMessages {
    private static final Logger log = LoggerFactory.getLogger(AnthropicMessages.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern KEY_LIKE = ProviderCatalog.keyPattern(6, "A-Za-z0-9_\\-");

    private final HttpClient http;
    private final URI messagesUri;
    private final String apiKey;
    private volatile Supplier<String> model;
    private final Duration readTimeout;
    private final int maxAttempts;
    private final long backoffMs;
    private final ObservationRegistry registry;

    public AnthropicMessages(String apiKey, String model, String baseUrl, Duration connectTimeout, Duration readTimeout,
                             int maxAttempts, long backoffMs, ObservationRegistry registry) {
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = () -> model;
        this.messagesUri = URI.create(trimSlash(baseUrl) + "/v1/messages");
        this.readTimeout = readTimeout;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.backoffMs = Math.max(0, backoffMs);
        this.registry = registry == null ? ObservationRegistry.NOOP : registry;
        this.http = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
    }

    public String model() {
        return model.get();
    }

    // ------------------------------------------------------------------ one reply

    public Reply send(MessagesRequest req) {
        String body = body(req, false);
        Observation obs = start(req);
        try (Observation.Scope ignored = obs.openScope()) {
            HttpResponse<String> res = withRetries(() -> http.send(request(body), HttpResponse.BodyHandlers.ofString()), true);
            JsonNode json = JSON.readTree(res.body());
            StringBuilder text = new StringBuilder();
            for (JsonNode block : json.path("content")) {
                if ("text".equals(block.path("type").asString()) && block.hasNonNull("text")) text.append(block.get("text").asString());
            }
            JsonNode usage = json.path("usage");
            Reply reply = new Reply(text.toString(), usage.path("input_tokens").asLong(0), usage.path("output_tokens").asLong(0),
                    json.path("stop_reason").asString(""), usage.path("cache_read_input_tokens").asLong(0), usage.path("cache_creation_input_tokens").asLong(0));
            finish(obs, reply);
            return reply;
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    // ------------------------------------------------------------------ tools

    /**
     * One model call with tools on offer. The request gains {@code tools} (name, description, input_schema) and {@code tool_choice};
     * the reply's {@code content} can hold {@code tool_use} blocks next to text. Nothing is run here: the caller runs the tools and
     * sends the results in the next call.
     */
    public com.aiengineering.plainllm.tools.ToolReply sendTools(com.aiengineering.plainllm.tools.ToolMessagesRequest req) {
        String body = ToolWire.body(JSON, model.get(), req);
        Observation obs = Spans.model(registry, "plain", model.get(), req.maxTokens(), null);
        Spans.prompt(obs, req.system(), ToolWire.forTrace(req.turns()));
        try (Observation.Scope ignored = obs.openScope()) {
            HttpResponse<String> res = withRetries(() -> http.send(request(body), HttpResponse.BodyHandlers.ofString()), true);
            var reply = ToolWire.reply(JSON.readTree(res.body()));
            Spans.modelDone(obs, reply.inputTokens(), reply.outputTokens(), reply.stopReason());
            return reply;
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    // ------------------------------------------------------------------ streaming

    /** Calls {@code onText} for each piece, then returns the totals. Blocks the calling thread until the stream ends. */
    public Reply stream(MessagesRequest req, Consumer<String> onText) {
        String body = body(req, true);
        Observation obs = start(req);
        long in = 0, out = 0, cacheRead = 0, cacheWrite = 0;
        String stop = "";
        try (Observation.Scope ignored = obs.openScope()) {
            HttpResponse<java.util.stream.Stream<String>> res = withRetries(() -> http.send(request(body), HttpResponse.BodyHandlers.ofLines()), false);
            if (res.statusCode() >= 400) {
                String err = String.join("\n", res.body().toList());
                throw new LlmHttpException(res.statusCode(), upstream(res.statusCode(), err), null);
            }
            StringBuilder all = new StringBuilder();
            try (var lines = res.body()) {
                for (var it = lines.iterator(); it.hasNext(); ) {
                    String line = it.next();
                    if (!line.startsWith("data:")) continue;
                    JsonNode ev = JSON.readTree(line.substring(5).strip());
                    switch (ev.path("type").asString("")) {
                        case "message_start" -> {
                            JsonNode u = ev.path("message").path("usage");
                            in = u.path("input_tokens").asLong(in);
                            cacheRead = u.path("cache_read_input_tokens").asLong(0);
                            cacheWrite = u.path("cache_creation_input_tokens").asLong(0);
                        }
                        case "content_block_delta" -> {
                            String t = ev.path("delta").path("text").asString("");
                            if (!t.isEmpty()) { all.append(t); onText.accept(t); }
                        }
                        case "message_delta" -> {
                            out = ev.path("usage").path("output_tokens").asLong(out);
                            stop = ev.path("delta").path("stop_reason").asString(stop);
                        }
                        case "error" -> throw new LlmHttpException(0, "Anthropic stream error: " + scrub(ev.path("error").path("message").asString("unknown")), null);
                        default -> { /* ping, content_block_start/stop, message_stop: nothing to do */ }
                    }
                }
            }
            Reply reply = new Reply(all.toString(), in, out, stop, cacheRead, cacheWrite);
            finish(obs, reply);
            return reply;
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    // ------------------------------------------------------------------ internals

    String body(MessagesRequest req, boolean stream) {
        ObjectNode root = JSON.createObjectNode();
        root.put("model", model.get());
        root.put("max_tokens", req.maxTokens());
        if (req.system() != null && !req.system().isBlank()) root.put("system", req.system());
        if (req.temperature() != null) root.put("temperature", req.temperature());
        if (stream) root.put("stream", true);
        if (req.cache()) root.putObject("cache_control").put("type", "ephemeral");   // automatic prompt caching
        if (req.jsonSchema() != null) {   // provider-native structured output: the API constrains the reply to this schema
            ObjectNode format = root.putObject("output_config").putObject("format");
            format.put("type", "json_schema");
            format.set("schema", JSON.readTree(req.jsonSchema()));
        }
        ArrayNode messages = root.putArray("messages");
        for (Turn t : req.turns()) messages.addObject().put("role", t.role()).put("content", t.content());
        return root.toString();
    }

    /** Reads the model from a shared holder on every call, so a retired model can be replaced while the app runs (see {@code ModelRef}). */
    public AnthropicMessages withModel(Supplier<String> model) {
        this.model = model;
        return this;
    }

    private HttpRequest request(String body) {
        return HttpRequest.newBuilder(messagesUri).timeout(readTimeout)
                .header("content-type", "application/json").header("x-api-key", apiKey).header("anthropic-version", "2023-06-01")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private interface Call<R> {
        HttpResponse<R> run() throws IOException, InterruptedException;
    }

    /** Retries what can succeed later. {@code failOnHttpError} is false for streams, whose error body the caller reads itself. */
    private <R> HttpResponse<R> withRetries(Call<R> call, boolean failOnHttpError) {
        for (int attempt = 1; ; attempt++) {
            // One HTTP span per attempt. It ends when the response HEADERS arrive: for a stream, reading the body afterwards is "streaming".
            Observation httpObs = Spans.http(registry, messagesUri.getHost(), "POST", messagesUri.getPath());
            try {
                HttpResponse<R> res = call.run();
                int status = res.statusCode();
                Spans.httpDone(httpObs, status);
                httpObs.stop();
                if (status < 400) return res;
                if (!retryable(status) || attempt >= maxAttempts) {
                    if (!failOnHttpError) return res;
                    throw new LlmHttpException(status, upstream(status, String.valueOf(res.body())), null);
                }
                log.warn("Anthropic answered HTTP {}; retry {} of {}", status, attempt, maxAttempts - 1);
                pause(attempt, res.headers().firstValue("retry-after").orElse(null));
            } catch (IOException e) {
                httpObs.error(e);
                httpObs.stop();
                if (attempt >= maxAttempts) throw new LlmHttpException(0, "Anthropic did not answer (timeout or network error) after " + attempt + " attempt(s).", e);
                log.warn("Anthropic call failed ({}); retry {} of {}", e.getClass().getSimpleName(), attempt, maxAttempts - 1);
                pause(attempt, null);
            } catch (InterruptedException e) {
                httpObs.stop();
                Thread.currentThread().interrupt();
                throw new LlmHttpException(0, "interrupted while waiting for Anthropic", e);
            }
        }
    }

    static boolean retryable(int status) {
        return status == 408 || status == 429 || status == 500 || status == 502 || status == 503 || status == 504 || status == 529;
    }

    private void pause(int attempt, String retryAfterSeconds) {
        long ms = backoffMs * (1L << (attempt - 1));
        try {
            if (retryAfterSeconds != null) ms = Math.max(ms, Math.min(5_000, Long.parseLong(retryAfterSeconds.trim()) * 1000));
        } catch (NumberFormatException ignore) {
            // keep the computed backoff
        }
        try {
            Thread.sleep(Math.min(ms, 5_000));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new LlmHttpException(0, "interrupted while waiting to retry", ie);
        }
    }

    /** Pulls {@code error.message} out of Anthropic's error JSON; falls back to the status code. Always scrubbed. */
    static String upstream(int status, String body) {
        try {
            String m = JSON.readTree(body).path("error").path("message").asString("");
            if (!m.isBlank()) return scrub(m);
        } catch (RuntimeException ignore) {
            // not JSON: fall through
        }
        return "HTTP " + status;
    }

    static String scrub(String text) {
        return KEY_LIKE.matcher(text).replaceAll("[key redacted]");
    }

    private Observation start(MessagesRequest req) {
        Observation obs = Spans.model(registry, "plain", model.get(), req.maxTokens(), req.temperature());
        Spans.prompt(obs, req.system(), req.turns());
        return obs;
    }

    private static void finish(Observation obs, Reply r) {
        Spans.modelDone(obs, r.inputTokens(), r.outputTokens(), r.stopReason(), r.cacheReadTokens(), r.cacheWriteTokens());
    }

    private static String trimSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }
}
