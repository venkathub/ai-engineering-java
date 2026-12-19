package com.aiengineering.llm.springai;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.StreamChunk;
import reactor.core.publisher.Flux;
import com.aiengineering.llm.chat.OpenAiChat;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * {@link OpenAiChat} through Spring AI's {@link OpenAiChatModel}.
 * <ul>
 *   <li><b>Which</b>: per-request options REPLACE the model default, so every options object here sets {@code model(...)}.</li>
 *   <li><b>How</b>: the chat model is built lazily on first use and wired to the shared observation registry, so its calls appear in the trace.</li>
 *   <li><b>Who</b>: needs {@code OPENAI_API_KEY}; a missing key fails THIS call only.</li>
 * </ul>
 */
@Component
public class SpringAiOpenAiChat implements OpenAiChat {
    private final String baseUrl;
    private volatile java.util.Map<String, String> extraHeaders = java.util.Map.of();
    private final String key;
    private volatile Supplier<String> model;
    private final ObservationRegistry registry;
    private final java.time.Duration readTimeout;
    private final int retries;
    private volatile OpenAiChatModel chatModel;

    @org.springframework.beans.factory.annotation.Autowired   // two constructors: tell Spring which one it may call
    public SpringAiOpenAiChat(@Value("${spring.ai.openai.api-key:missing}") String key,
                              @Value("${lab.openai-model:gpt-4o-mini}") String model,
                              @Value("${lab.http.read-timeout-ms:60000}") int readTimeoutMs,
                              @Value("${lab.http.max-attempts:3}") int maxAttempts,
                              ObservationRegistry registry) {
        this(key, model, null, readTimeoutMs, maxAttempts, registry);
    }

    /** A gateway that speaks the OpenAI API (OpenCode, AICredits): same adapter, other base URL, key and model. */
    public SpringAiOpenAiChat(String key, String model, String baseUrl, int readTimeoutMs, int maxAttempts, ObservationRegistry registry) {
        this.baseUrl = baseUrl;
        this.readTimeout = java.time.Duration.ofMillis(readTimeoutMs);
        this.retries = Math.max(0, maxAttempts - 1);
        this.key = key;
        this.model = () -> model;
        this.registry = registry;
    }

    @Override
    public ChatOutcome call(String prompt, Double temperature, Double topP) {
        var options = OpenAiChatOptions.builder().model(model.get());
        if (temperature != null) options.temperature(temperature);
        if (topP != null) options.topP(topP);
        return ChatResponses.toOutcome(chatModel().call(new Prompt(prompt, options.build())));
    }

    @Override
    public ChatOutcome complete(com.aiengineering.llm.chat.ChatRequest req) {
        return ChatResponses.toOutcome(chatModel().call(prompt(req, false)));
    }

    @Override
    public Flux<StreamChunk> stream(com.aiengineering.llm.chat.ChatRequest req) {
        var last = new java.util.concurrent.atomic.AtomicReference<org.springframework.ai.chat.metadata.Usage>();
        var finish = new java.util.concurrent.atomic.AtomicReference<String>();
        Flux<StreamChunk> pieces = withHttpSpan(Flux.defer(() -> chatModel().stream(prompt(req, true))))
                .doOnNext(r -> {
                    var meta = r.getResult() == null ? null : r.getResult().getMetadata();
                    if (meta != null && meta.getFinishReason() != null && !meta.getFinishReason().isBlank()) finish.set(meta.getFinishReason());
                    var u = r.getMetadata() == null ? null : r.getMetadata().getUsage();
                    if (u != null && u.getTotalTokens() != null && u.getTotalTokens() > 0) last.set(u);
                })
                .filter(r -> r.getResult() != null && r.getResult().getOutput() != null && r.getResult().getOutput().getText() != null
                        && !r.getResult().getOutput().getText().isEmpty())
                .map(r -> (StreamChunk) new StreamChunk.Text(r.getResult().getOutput().getText()));
        return pieces.concatWith(Flux.defer(() -> {
            var tail = new java.util.ArrayList<StreamChunk>();
            var u = last.get();
            if (u != null) tail.add(new StreamChunk.Usage(ChatResponses.uncachedInput(u), u.getCompletionTokens()));
            if (req.jsonSchema() != null) tail.add(new StreamChunk.Stop(finish.get()));
            return Flux.fromIterable(tail);
        }));
    }

    private Prompt prompt(com.aiengineering.llm.chat.ChatRequest req, boolean stream) {
        var messages = new java.util.ArrayList<org.springframework.ai.chat.messages.Message>();
        if (req.system() != null && !req.system().isBlank()) messages.add(new org.springframework.ai.chat.messages.SystemMessage(req.system()));
        for (var m : req.messages()) {
            messages.add("assistant".equals(m.role()) ? new org.springframework.ai.chat.messages.AssistantMessage(m.content())
                    : new org.springframework.ai.chat.messages.UserMessage(m.content()));
        }
        var options = OpenAiChatOptions.builder().model(model.get());
        if (req.maxTokens() != null) options.maxCompletionTokens(req.maxTokens());
        if (req.temperature() != null) options.temperature(req.temperature());
        if (req.jsonSchema() != null) options.outputSchema(req.jsonSchema());   // OpenAI: response_format json_schema, strict
        if (stream) options.streamUsage(true);
        return new Prompt(messages, options.build());
    }

    @Override
    public Flux<StreamChunk> stream(String prompt, Double temperature, Double topP) {
        var options = OpenAiChatOptions.builder().model(model.get()).streamUsage(true);
        if (temperature != null) options.temperature(temperature);
        if (topP != null) options.topP(topP);
        var last = new java.util.concurrent.atomic.AtomicReference<org.springframework.ai.chat.metadata.Usage>();
        Flux<StreamChunk> pieces = withHttpSpan(Flux.defer(() -> chatModel().stream(new Prompt(prompt, options.build()))))
                .doOnNext(r -> {
                    var u = r.getMetadata() == null ? null : r.getMetadata().getUsage();
                    if (u != null && u.getTotalTokens() != null && u.getTotalTokens() > 0) last.set(u);
                })
                .filter(r -> r.getResult() != null && r.getResult().getOutput() != null && r.getResult().getOutput().getText() != null
                        && !r.getResult().getOutput().getText().isEmpty())
                .map(r -> (StreamChunk) new StreamChunk.Text(r.getResult().getOutput().getText()));
        return pieces.concatWith(Flux.defer(() -> {
            var u = last.get();
            return u == null ? Flux.<StreamChunk>empty() : Flux.just(new StreamChunk.Usage(u.getPromptTokens(), u.getCompletionTokens()));
        }));
    }

    /**
     * Spring AI's OpenAI model reports an HTTP step for a normal call but not for a stream (its streaming client is not instrumented), so the journal
     * could not split a streamed call into "prepare / network / finish". This adds that step around the whole stream exchange: it starts when the
     * stream is opened and ends on completion, error or cancel. It times the exchange as a whole, not each network chunk.
     */
    private <T> Flux<T> withHttpSpan(Flux<T> stream) {
        return Flux.defer(() -> {
            var holder = new java.util.concurrent.atomic.AtomicReference<io.micrometer.observation.Observation>();
            return stream
                    .doOnSubscribe(sub -> holder.set(com.aiengineering.plainllm.Spans.http(registry, hostOf(baseUrl), "POST", "/v1/chat/completions")))
                    .doOnError(e -> { var o = holder.get(); if (o != null) o.error(e); })
                    .doFinally(sig -> {
                        var o = holder.getAndSet(null);
                        if (o == null) return;
                        if (sig == reactor.core.publisher.SignalType.ON_COMPLETE) com.aiengineering.plainllm.Spans.httpDone(o, 200);
                        o.stop();
                    });
        });
    }

    private static String hostOf(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) return "api.openai.com";
        try { return java.net.URI.create(baseUrl).getHost(); } catch (RuntimeException e) { return "openai"; }
    }

    /** Extra request headers for gateways that want them (OpenCode's Go plan needs {@code x-opencode-session}). Set once, before the first call. */
    public SpringAiOpenAiChat withHeaders(java.util.Map<String, String> headers) {
        this.extraHeaders = java.util.Map.copyOf(headers);
        return this;
    }

    /** Reads the model from a shared holder on every call, so a retired model can be replaced while the app runs (see {@code ModelRef}). */
    public SpringAiOpenAiChat withModel(Supplier<String> model) {
        this.model = model;
        return this;
    }

    private OpenAiChatModel chatModel() {
        if (key == null || key.isBlank() || "missing".equals(key)) throw new IllegalStateException("No API key is set for this provider (see .env)");
        if (chatModel == null) {
            var base = OpenAiChatOptions.builder().apiKey(key).model(model.get()).timeout(readTimeout).maxRetries(retries);
            if (baseUrl != null && !baseUrl.isBlank()) base.baseUrl(baseUrl);
            if (!extraHeaders.isEmpty()) base.customHeaders(extraHeaders);
            chatModel = OpenAiChatModel.builder()
                    .options(base.build())
                    .observationRegistry(registry)
                    .build();
        }
        return chatModel;
    }
}
