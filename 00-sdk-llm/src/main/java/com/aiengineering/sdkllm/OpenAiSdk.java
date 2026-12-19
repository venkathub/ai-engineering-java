package com.aiengineering.sdkllm;

import com.aiengineering.plainllm.LlmHttpException;
import com.aiengineering.plainllm.Reply;
import com.aiengineering.plainllm.Spans;
import com.aiengineering.providers.ProviderCatalog;
import com.openai.client.OpenAIClient;
import com.openai.client.OpenAIClientImpl;
import com.openai.core.ClientOptions;
import com.openai.errors.OpenAIException;
import com.openai.errors.OpenAIServiceException;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

import java.time.Duration;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * The OFFICIAL OpenAI Java SDK, driven directly: no Spring, no Spring AI. The OpenAI twin of {@link AnthropicSdk}.
 * It also serves any OpenAI-compatible gateway (OpenCode, AICredits): only the base URL, key and model differ; {@code provider} is the trace name.
 * <ul>
 *   <li><b>What the SDK adds over plain HTTP</b>: typed {@code ChatCompletionCreateParams} / {@code ChatCompletion}, retries with backoff, typed errors.</li>
 *   <li><b>Transport</b>: {@link JdkOpenAiTransport} (the SDK's OkHttp artifact is not in the offline Maven cache).</li>
 *   <li><b>Key</b>: handed to the SDK, which sends it as a bearer token; never logged. Built on first use so the app boots without a key.</li>
 * </ul>
 */
public final class OpenAiSdk {
    private static final Pattern KEY_LIKE = ProviderCatalog.keyPattern(8, "A-Za-z0-9_\\-");

    private final String provider;
    private final String apiKey;
    private volatile Supplier<String> model;
    private final String baseUrl;
    private final Duration connectTimeout;
    private final Duration readTimeout;
    private final int maxRetries;
    private final ObservationRegistry registry;
    private volatile OpenAIClient client;
    private volatile java.util.Map<String, String> extraHeaders = java.util.Map.of();

    public OpenAiSdk(String apiKey, String model, String baseUrl, Duration connectTimeout, Duration readTimeout, int maxRetries, ObservationRegistry registry) {
        this("openai", apiKey, model, baseUrl, connectTimeout, readTimeout, maxRetries, registry);
    }

    public OpenAiSdk(String provider, String apiKey, String model, String baseUrl, Duration connectTimeout, Duration readTimeout, int maxRetries, ObservationRegistry registry) {
        this.provider = provider;
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = () -> model;
        this.baseUrl = baseUrl;
        this.connectTimeout = connectTimeout;
        this.readTimeout = readTimeout;
        this.maxRetries = maxRetries;
        this.registry = registry == null ? ObservationRegistry.NOOP : registry;
    }

    /** Extra request headers for gateways that want them (OpenCode's Go plan needs {@code x-opencode-session}). Set once, before the first call. */
    public OpenAiSdk withHeaders(java.util.Map<String, String> headers) {
        this.extraHeaders = java.util.Map.copyOf(headers);
        return this;
    }

    /** Reads the model from a shared holder on every call, so a retired model can be replaced while the app runs (see {@code ModelRef}). */
    public OpenAiSdk withModel(Supplier<String> model) {
        this.model = model;
        return this;
    }

    private OpenAIClient client() {
        OpenAIClient c = client;
        if (c != null) return c;
        synchronized (this) {
            if (client == null) {
                if (apiKey.isBlank() || "missing".equals(apiKey)) throw new LlmHttpException(401, "No API key is set for this provider.", null);
                ClientOptions.Builder o = ClientOptions.builder()
                        .httpClient(new JdkOpenAiTransport(connectTimeout, readTimeout, registry))
                        .checkJacksonVersionCompatibility(false)
                        .timeout(readTimeout)
                        .maxRetries(maxRetries)
                        .apiKey(apiKey);
                extraHeaders.forEach(o::putHeader);
                if (baseUrl != null && !baseUrl.isBlank()) o.baseUrl(baseUrl.replaceAll("/+$", "") + "/v1");
                client = new OpenAIClientImpl(o.build());
            }
            return client;
        }
    }

    /** @param temperature null = provider default; @param topP null = provider default */
    public Reply send(String prompt, Double temperature, Double topP) {
        Observation obs = Spans.model(registry, provider, "sdk", model.get(), null, temperature);
        Spans.prompt(obs, prompt);
        try (Observation.Scope ignored = obs.openScope()) {
            ChatCompletionCreateParams.Builder b = ChatCompletionCreateParams.builder().model(model.get()).addUserMessage(prompt);
            if (temperature != null) b.temperature(temperature);
            if (topP != null) b.topP(topP);
            ChatCompletion c = client().chat().completions().create(b.build());
            var choice = c.choices().get(0);
            String text = choice.message().content().orElse("");
            long in = c.usage().map(u -> u.promptTokens()).orElse(0L), out = c.usage().map(u -> u.completionTokens()).orElse(0L);
            String stop = choice.finishReason().asString();
            Spans.modelDone(obs, in, out, stop);
            return new Reply(text, in, out, stop);
        } catch (OpenAIServiceException e) {
            obs.error(e);
            throw new LlmHttpException(e.statusCode(), provider + " answered HTTP " + e.statusCode() + ": " + scrub(e.getMessage()), e);
        } catch (OpenAIException e) {
            obs.error(e);
            throw new LlmHttpException(0, provider + " SDK call failed: " + scrub(e.getMessage()), e);
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    /** Streams text pieces to {@code onText} (the SDK's chunk objects); the last chunk carries the usage because {@code includeUsage} is set. */
    public Reply stream(String prompt, Double temperature, Double topP, java.util.function.Consumer<String> onText) {
        Observation obs = Spans.model(registry, provider, "sdk", model.get(), null, temperature);
        Spans.prompt(obs, prompt);
        StringBuilder all = new StringBuilder();
        long[] tokens = new long[2];
        String[] stop = {""};
        try (Observation.Scope ignored = obs.openScope()) {
            ChatCompletionCreateParams.Builder b = ChatCompletionCreateParams.builder().model(model.get()).addUserMessage(prompt)
                    .streamOptions(com.openai.models.chat.completions.ChatCompletionStreamOptions.builder().includeUsage(true).build());
            if (temperature != null) b.temperature(temperature);
            if (topP != null) b.topP(topP);
            try (var response = client().chat().completions().createStreaming(b.build())) {
                response.stream().forEach(chunk -> {
                    for (var choice : chunk.choices()) {
                        choice.delta().content().filter(t -> !t.isEmpty()).ifPresent(t -> { all.append(t); onText.accept(t); });
                        choice.finishReason().ifPresent(f -> stop[0] = f.asString());
                    }
                    chunk.usage().ifPresent(u -> { tokens[0] = u.promptTokens(); tokens[1] = u.completionTokens(); });
                });
            }
            Spans.modelDone(obs, tokens[0], tokens[1], stop[0]);
            return new Reply(all.toString(), tokens[0], tokens[1], stop[0]);
        } catch (OpenAIServiceException e) {
            obs.error(e);
            throw new LlmHttpException(e.statusCode(), provider + " answered HTTP " + e.statusCode() + ": " + scrub(e.getMessage()), e);
        } catch (OpenAIException e) {
            obs.error(e);
            throw new LlmHttpException(0, provider + " SDK stream failed: " + scrub(e.getMessage()), e);
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    /**
     * The full-featured call (system text, several turns, output cap, optional strict JSON schema), mirror of
     * {@code OpenAiChatCompletions.chat}. A refusal ({@code message.refusal}) is reported as stop reason {@code refusal} with empty text;
     * input tokens exclude the cached ones, which are reported separately (OpenAI's {@code prompt_tokens} includes them).
     */
    public com.aiengineering.plainllm.Reply chat(com.aiengineering.plainllm.MessagesRequest req) {
        Observation obs = Spans.model(registry, provider, "sdk", model.get(), null, req.temperature());
        Spans.prompt(obs, promptText(req));
        try (Observation.Scope ignored = obs.openScope()) {
            ChatCompletion c = client().chat().completions().create(chatParams(req, false));
            var choice = c.choices().get(0);
            String refusal = choice.message().refusal().orElse("");
            long prompt = c.usage().map(u -> u.promptTokens()).orElse(0L), out = c.usage().map(u -> u.completionTokens()).orElse(0L);
            long cached = c.usage().flatMap(u -> u.promptTokensDetails()).flatMap(d -> d.cachedTokens()).orElse(0L);
            String stop = refusal.isEmpty() ? choice.finishReason().asString() : "refusal";
            Spans.modelDone(obs, Math.max(0, prompt - cached), out, stop, cached, 0);
            return new com.aiengineering.plainllm.Reply(refusal.isEmpty() ? choice.message().content().orElse("") : "", Math.max(0, prompt - cached), out, stop, cached, 0);
        } catch (OpenAIServiceException e) {
            obs.error(e);
            throw new LlmHttpException(e.statusCode(), provider + " answered HTTP " + e.statusCode() + ": " + scrub(e.getMessage()), e);
        } catch (OpenAIException e) {
            obs.error(e);
            throw new LlmHttpException(0, provider + " SDK call failed: " + scrub(e.getMessage()), e);
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    /** {@link #chat} as a stream. */
    public com.aiengineering.plainllm.Reply chatStream(com.aiengineering.plainllm.MessagesRequest req, java.util.function.Consumer<String> onText) {
        Observation obs = Spans.model(registry, provider, "sdk", model.get(), null, req.temperature());
        Spans.prompt(obs, promptText(req));
        StringBuilder all = new StringBuilder();
        long[] n = new long[3];   // prompt, completion, cached
        String[] stop = {""};
        boolean[] refused = {false};
        try (Observation.Scope ignored = obs.openScope()) {
            try (var response = client().chat().completions().createStreaming(chatParams(req, true))) {
                response.stream().forEach(chunk -> {
                    for (var choice : chunk.choices()) {
                        choice.delta().refusal().filter(t -> !t.isEmpty()).ifPresent(t -> refused[0] = true);
                        choice.delta().content().filter(t -> !t.isEmpty()).ifPresent(t -> { all.append(t); onText.accept(t); });
                        choice.finishReason().ifPresent(f -> stop[0] = f.asString());
                    }
                    chunk.usage().ifPresent(u -> {
                        n[0] = u.promptTokens();
                        n[1] = u.completionTokens();
                        n[2] = u.promptTokensDetails().flatMap(d -> d.cachedTokens()).orElse(0L);
                    });
                });
            }
            if (refused[0]) stop[0] = "refusal";
            Spans.modelDone(obs, Math.max(0, n[0] - n[2]), n[1], stop[0], n[2], 0);
            return new com.aiengineering.plainllm.Reply(all.toString(), Math.max(0, n[0] - n[2]), n[1], stop[0], n[2], 0);
        } catch (OpenAIServiceException e) {
            obs.error(e);
            throw new LlmHttpException(e.statusCode(), provider + " answered HTTP " + e.statusCode() + ": " + scrub(e.getMessage()), e);
        } catch (OpenAIException e) {
            obs.error(e);
            throw new LlmHttpException(0, provider + " SDK stream failed: " + scrub(e.getMessage()), e);
        } catch (RuntimeException e) {
            obs.error(e);
            throw e;
        } finally {
            obs.stop();
        }
    }

    @SuppressWarnings("unchecked")
    private ChatCompletionCreateParams chatParams(com.aiengineering.plainllm.MessagesRequest req, boolean stream) {
        ChatCompletionCreateParams.Builder b = ChatCompletionCreateParams.builder().model(model.get()).maxCompletionTokens((long) req.maxTokens());
        if (req.system() != null && !req.system().isBlank()) b.addSystemMessage(req.system());
        for (var t : req.turns()) {
            if ("assistant".equals(t.role())) b.addAssistantMessage(t.content()); else b.addUserMessage(t.content());
        }
        if (req.temperature() != null) b.temperature(req.temperature());
        if (req.jsonSchema() != null) {
            var schema = com.openai.models.ResponseFormatJsonSchema.JsonSchema.Schema.builder();
            new tools.jackson.databind.json.JsonMapper().readValue(req.jsonSchema(), java.util.Map.class)
                    .forEach((k, v) -> schema.putAdditionalProperty((String) k, com.openai.core.JsonValue.from(v)));
            b.responseFormat(com.openai.models.ResponseFormatJsonSchema.builder().jsonSchema(
                    com.openai.models.ResponseFormatJsonSchema.JsonSchema.builder().name("reply").strict(true).schema(schema.build()).build()).build());
        }
        if (stream) b.streamOptions(com.openai.models.chat.completions.ChatCompletionStreamOptions.builder().includeUsage(true).build());
        return b.build();
    }

    private static String promptText(com.aiengineering.plainllm.MessagesRequest req) {
        StringBuilder sb = new StringBuilder();
        if (req.system() != null) sb.append(req.system()).append("\n\n");
        for (var t : req.turns()) sb.append(t.content()).append('\n');
        return sb.toString();
    }

    private static String scrub(String s) {
        return s == null ? "" : KEY_LIKE.matcher(s).replaceAll("sk-***");
    }
}
