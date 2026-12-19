package com.aiengineering.plainllm;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * OpenAI's Chat Completions API over the plain JDK {@link HttpClient}: no Spring, no Spring AI, no OpenAI SDK.
 * <ul>
 *   <li><b>What</b>: {@code POST /v1/chat/completions}; reads the first choice's text, the token counts and the finish reason.</li>
 *   <li><b>Why</b>: the OpenAI twin of {@link AnthropicMessages}, so you can compare the same three levels (framework, SDK, raw HTTP) for OpenAI.</li>
 *   <li><b>Which servers</b>: any server that speaks this API: OpenAI itself, or a gateway such as OpenCode or AICredits (a different base URL, key and model).
 *       {@code provider} is only the name shown in traces ("openai", "opencode", "aicredits").</li>
 *   <li><b>How</b>: the key goes in an {@code Authorization} header and is never logged; 408/429/5xx and network errors are retried with a doubling pause,
 *       other 4xx never; upstream error text is scrubbed of anything key-shaped. {@link #send} waits for the whole answer; {@link #stream} reads the Server-Sent Events as they arrive.</li>
 *   <li><b>Tracing</b>: the same {@code gen_ai.client.operation} and {@code http.client.requests} spans as the other engines (see {@link Spans}).</li>
 * </ul>
 */
public final class OpenAiChatCompletions {
    private static final Logger log = LoggerFactory.getLogger(OpenAiChatCompletions.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final String apiKey;
    private volatile Supplier<String> model;
    private final URI uri;
    private final HttpClient http;
    private final Duration readTimeout;
    private final int maxAttempts;
    private final long backoffMs;
    private final ObservationRegistry registry;
    private final String provider;
    private volatile java.util.Map<String, String> extraHeaders = java.util.Map.of();

    public OpenAiChatCompletions(String apiKey, String model, String baseUrl, Duration connectTimeout, Duration readTimeout,
                                 int maxAttempts, long backoffMs, ObservationRegistry registry) {
        this("openai", apiKey, model, baseUrl, connectTimeout, readTimeout, maxAttempts, backoffMs, registry);
    }

    public OpenAiChatCompletions(String provider, String apiKey, String model, String baseUrl, Duration connectTimeout, Duration readTimeout,
                                 int maxAttempts, long backoffMs, ObservationRegistry registry) {
        this.provider = provider;
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = () -> model;
        String base = baseUrl == null || baseUrl.isBlank() ? "https://api.openai.com" : baseUrl.replaceAll("/+$", "");
        this.uri = URI.create(base + "/v1/chat/completions");
        this.http = HttpClient.newBuilder().connectTimeout(connectTimeout).version(HttpClient.Version.HTTP_1_1).build();
        this.readTimeout = readTimeout;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.backoffMs = Math.max(1, backoffMs);
        this.registry = registry == null ? ObservationRegistry.NOOP : registry;
    }

    /** @param temperature null = provider default; @param topP null = provider default */
    public Reply send(String prompt, Double temperature, Double topP) {
        requireKey();
        String body = body(prompt, temperature, topP, false);
        Observation obs = Spans.model(registry, provider, "plain", model.get(), null, temperature);
        Spans.prompt(obs, prompt);
        try (Observation.Scope ignored = obs.openScope()) {
            HttpResponse<String> res = withRetries(body, HttpResponse.BodyHandlers.ofString());
            JsonNode j = JSON.readTree(res.body());
            JsonNode choice = j.path("choices").path(0);
            Reply r = new Reply(choice.path("message").path("content").asString(""), j.path("usage").path("prompt_tokens").asLong(0),
                    j.path("usage").path("completion_tokens").asLong(0), choice.path("finish_reason").asString(""));
            Spans.modelDone(obs, r.inputTokens(), r.outputTokens(), r.stopReason());
            return r;
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    /**
     * Streams the answer: every text piece goes to {@code onText} as it arrives. The server sends {@code data: {json}} lines and ends with
     * {@code data: [DONE]}; the token counts arrive in a last chunk because the request sets {@code stream_options.include_usage}.
     * A piece is a network chunk, not a token. Returns the full text and the totals.
     */
    public Reply stream(String prompt, Double temperature, Double topP, Consumer<String> onText) {
        requireKey();
        String body = body(prompt, temperature, topP, true);
        Observation obs = Spans.model(registry, provider, "plain", model.get(), null, temperature);
        Spans.prompt(obs, prompt);
        try (Observation.Scope ignored = obs.openScope()) {
            HttpResponse<java.util.stream.Stream<String>> res = withRetries(body, HttpResponse.BodyHandlers.ofLines());
            StringBuilder all = new StringBuilder();
            long in = 0, out = 0;
            String stop = "";
            try (var lines = res.body()) {
                for (var it = lines.iterator(); it.hasNext(); ) {
                    String line = it.next();
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).strip();
                    if (data.equals("[DONE]")) break;
                    JsonNode ev = JSON.readTree(data);
                    if (ev.has("error")) throw new LlmHttpException(0, "OpenAI stream error: " + AnthropicMessages.scrub(ev.path("error").path("message").asString("unknown")), null);
                    JsonNode choice = ev.path("choices").path(0);
                    String piece = choice.path("delta").path("content").asString("");
                    if (!piece.isEmpty()) { all.append(piece); onText.accept(piece); }
                    String fin = choice.path("finish_reason").asString("");
                    if (!fin.isEmpty()) stop = fin;
                    if (ev.path("usage").isObject()) {
                        in = ev.path("usage").path("prompt_tokens").asLong(in);
                        out = ev.path("usage").path("completion_tokens").asLong(out);
                    }
                }
            }
            Reply r = new Reply(all.toString(), in, out, stop);
            Spans.modelDone(obs, in, out, stop);
            return r;
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    /**
     * The full-featured call: system text, several turns, an output cap, and an optional JSON schema that OpenAI enforces
     * ({@code response_format: {type: json_schema, strict: true}}). Differences from the Anthropic path, all handled here:
     * a refusal arrives in {@code message.refusal} (reported as stop reason {@code refusal}, empty text); caching is automatic on OpenAI
     * (nothing to ask for), and {@code prompt_tokens} INCLUDES the cached ones, so this reports uncached input plus a separate cache-read count,
     * the same meaning as on the Anthropic engines.
     */
    public Reply chat(MessagesRequest req) {
        requireKey();
        String body = chatBody(req, false);
        Observation obs = Spans.model(registry, provider, "plain", model.get(), null, req.temperature());
        Spans.prompt(obs, promptText(req));
        try (Observation.Scope ignored = obs.openScope()) {
            HttpResponse<String> res = withRetries(body, HttpResponse.BodyHandlers.ofString());
            JsonNode j = JSON.readTree(res.body());
            JsonNode choice = j.path("choices").path(0);
            String refusal = choice.path("message").path("refusal").asString("");
            long cached = j.path("usage").path("prompt_tokens_details").path("cached_tokens").asLong(0);
            long prompt = j.path("usage").path("prompt_tokens").asLong(0);
            Reply r = new Reply(refusal.isEmpty() ? choice.path("message").path("content").asString("") : "", Math.max(0, prompt - cached),
                    j.path("usage").path("completion_tokens").asLong(0), refusal.isEmpty() ? choice.path("finish_reason").asString("") : "refusal", cached, 0);
            Spans.modelDone(obs, r.inputTokens(), r.outputTokens(), r.stopReason(), cached, 0);
            return r;
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    /** {@link #chat} as a stream: text pieces go to {@code onText}; the totals and the stop reason come back in the {@link Reply}. */
    public Reply chatStream(MessagesRequest req, Consumer<String> onText) {
        requireKey();
        String body = chatBody(req, true);
        Observation obs = Spans.model(registry, provider, "plain", model.get(), null, req.temperature());
        Spans.prompt(obs, promptText(req));
        try (Observation.Scope ignored = obs.openScope()) {
            HttpResponse<java.util.stream.Stream<String>> res = withRetries(body, HttpResponse.BodyHandlers.ofLines());
            StringBuilder all = new StringBuilder();
            long prompt = 0, out = 0, cached = 0;
            String stop = "";
            boolean refused = false;
            try (var lines = res.body()) {
                for (var it = lines.iterator(); it.hasNext(); ) {
                    String line = it.next();
                    if (!line.startsWith("data:")) continue;
                    String data = line.substring(5).strip();
                    if (data.equals("[DONE]")) break;
                    JsonNode ev = JSON.readTree(data);
                    if (ev.has("error")) throw new LlmHttpException(0, "OpenAI stream error: " + AnthropicMessages.scrub(ev.path("error").path("message").asString("unknown")), null);
                    JsonNode choice = ev.path("choices").path(0);
                    if (!choice.path("delta").path("refusal").asString("").isEmpty()) refused = true;
                    String piece = choice.path("delta").path("content").asString("");
                    if (!piece.isEmpty()) { all.append(piece); onText.accept(piece); }
                    String fin = choice.path("finish_reason").asString("");
                    if (!fin.isEmpty()) stop = fin;
                    if (ev.path("usage").isObject()) {
                        prompt = ev.path("usage").path("prompt_tokens").asLong(prompt);
                        out = ev.path("usage").path("completion_tokens").asLong(out);
                        cached = ev.path("usage").path("prompt_tokens_details").path("cached_tokens").asLong(cached);
                    }
                }
            }
            if (refused) stop = "refusal";
            Reply r = new Reply(all.toString(), Math.max(0, prompt - cached), out, stop, cached, 0);
            Spans.modelDone(obs, Math.max(0, prompt - cached), out, stop, cached, 0);
            return r;
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    private static String promptText(MessagesRequest req) {
        StringBuilder sb = new StringBuilder();
        if (req.system() != null) sb.append(req.system()).append("\n\n");
        for (var t : req.turns()) sb.append(t.content()).append('\n');
        return sb.toString();
    }

    private String chatBody(MessagesRequest req, boolean stream) {
        ObjectNode root = JSON.createObjectNode();
        root.put("model", model.get());
        var msgs = root.putArray("messages");
        if (req.system() != null && !req.system().isBlank()) msgs.addObject().put("role", "system").put("content", req.system());
        for (var t : req.turns()) msgs.addObject().put("role", t.role()).put("content", t.content());
        root.put("max_completion_tokens", req.maxTokens());
        if (req.temperature() != null) root.put("temperature", req.temperature());
        if (req.jsonSchema() != null) {
            ObjectNode js = root.putObject("response_format").put("type", "json_schema").putObject("json_schema");
            js.put("name", "reply").put("strict", true);
            js.set("schema", JSON.readTree(req.jsonSchema()));
        }
        if (stream) {
            root.put("stream", true);
            root.putObject("stream_options").put("include_usage", true);
        }
        return JSON.writeValueAsString(root);
    }

    /** Extra request headers for gateways that want them (OpenCode's Go plan needs {@code x-opencode-session}). Set once, before the first call. */
    public OpenAiChatCompletions withHeaders(java.util.Map<String, String> headers) {
        this.extraHeaders = java.util.Map.copyOf(headers);
        return this;
    }

    /** Reads the model from a shared holder on every call, so a retired model can be replaced while the app runs (see {@code ModelRef}). */
    public OpenAiChatCompletions withModel(Supplier<String> model) {
        this.model = model;
        return this;
    }

    private void requireKey() {
        if (apiKey.isBlank() || "missing".equals(apiKey)) throw new LlmHttpException(401, "No API key is set for this provider.", null);
    }

    private String body(String prompt, Double temperature, Double topP, boolean stream) {
        ObjectNode root = JSON.createObjectNode();
        root.put("model", model.get());
        root.putArray("messages").addObject().put("role", "user").put("content", prompt);
        if (temperature != null) root.put("temperature", temperature);
        if (topP != null) root.put("top_p", topP);
        if (stream) {
            root.put("stream", true);
            root.putObject("stream_options").put("include_usage", true);
        }
        return JSON.writeValueAsString(root);
    }

    private <R> HttpResponse<R> withRetries(String body, HttpResponse.BodyHandler<R> handler) {
        HttpRequest.Builder rb = HttpRequest.newBuilder(uri).timeout(readTimeout)
                .header("content-type", "application/json").header("authorization", "Bearer " + apiKey);
        extraHeaders.forEach(rb::header);
        HttpRequest req = rb.POST(HttpRequest.BodyPublishers.ofString(body)).build();
        for (int attempt = 1; ; attempt++) {
            Observation httpObs = Spans.http(registry, uri.getHost(), "POST", uri.getPath());
            try {
                HttpResponse<R> res = http.send(req, handler);
                Spans.httpDone(httpObs, res.statusCode());
                httpObs.stop();
                if (res.statusCode() < 400) return res;
                if (!AnthropicMessages.retryable(res.statusCode()) || attempt >= maxAttempts) {
                    throw new LlmHttpException(res.statusCode(), AnthropicMessages.upstream(res.statusCode(), errorText(res.body())), null);
                }
                log.warn("{} answered HTTP {}; retry {} of {}", provider, res.statusCode(), attempt, maxAttempts - 1);
            } catch (IOException e) {
                httpObs.error(e);
                httpObs.stop();
                if (attempt >= maxAttempts) throw new LlmHttpException(0, provider + " did not answer (timeout or network error) after " + attempt + " attempt(s).", e);
                log.warn("{} call failed ({}); retry {} of {}", provider, e.getClass().getSimpleName(), attempt, maxAttempts - 1);
            } catch (InterruptedException e) {
                httpObs.stop();
                Thread.currentThread().interrupt();
                throw new LlmHttpException(0, "interrupted while waiting for " + provider, e);
            }
            try {
                Thread.sleep(Math.min(backoffMs * (1L << (attempt - 1)), 5_000));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new LlmHttpException(0, "interrupted while waiting to retry", ie);
            }
        }
    }

    /** The body of a failed response, as text, whether it was read as one string or as a stream of lines. */
    private static String errorText(Object body) {
        if (body instanceof java.util.stream.Stream<?> lines) return lines.map(String::valueOf).collect(java.util.stream.Collectors.joining("\n"));
        return String.valueOf(body);
    }
}
