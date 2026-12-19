package com.aiengineering.llm.springai;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.Msg;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.llm.chat.LlmChat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.anthropic.AnthropicCacheOptions;
import org.springframework.ai.anthropic.AnthropicCacheStrategy;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * <b>Adapter</b>: the {@link LlmChat} port on top of Spring AI's {@link ChatClient}.
 *
 * <ul>
 *   <li><b>What</b>: the only class that builds ChatClient requests for the app's configured chat model.</li>
 *   <li><b>Why</b>: keeps Spring AI and provider option classes ({@link AnthropicChatOptions}) out of the application layer.</li>
 *   <li><b>Which</b>: the provider is chosen by {@code spring.ai.model.chat} in application.yml; nothing here names a model.</li>
 *   <li><b>How</b>: one ChatClient is built once and reused (thread-safe). maxTokens and temperature go in as per-request options.
 *       Note: Spring AI 2.1.1 drops temperature/top-p/top-k for Anthropic and logs a WARN, so temperature has no effect through this adapter.</li>
 * </ul>
 */
@Component
public class SpringAiLlmChat implements LlmChat {
    private static final Logger log = LoggerFactory.getLogger(SpringAiLlmChat.class);

    private final ChatClient client;
    private final ChatModel chatModel;
    private volatile Supplier<String> model;   // null = the model the builder was configured with

    public SpringAiLlmChat(ChatClient.Builder builder, ChatModel chatModel) {
        this.client = builder.build();
        this.chatModel = chatModel;
    }

    /** Reads the model from a shared holder on every request, so a retired model can be replaced while the app runs (see {@code ModelRef}). */
    public SpringAiLlmChat withModel(Supplier<String> model) {
        this.model = model;
        return this;
    }

    private AnthropicChatOptions.Builder options() {
        var options = AnthropicChatOptions.builder();
        Supplier<String> current = model;
        if (current != null) options.model(current.get());
        return options;
    }

    @Override
    public ChatOutcome complete(ChatRequest req) {
        var spec = client.prompt();
        if (req.system() != null && !req.system().isBlank()) spec = spec.system(req.system());
        spec = spec.messages(toMessages(req.messages()));
        var options = options();
        if (req.maxTokens() != null) options.maxTokens(req.maxTokens());
        if (req.temperature() != null) options.temperature(req.temperature());
        if (req.jsonSchema() != null) options.outputSchema(req.jsonSchema());   // provider-native structured output (output_config.format)
        if (req.cache()) options.cacheOptions(AnthropicCacheOptions.builder().strategy(AnthropicCacheStrategy.SYSTEM_ONLY).build());   // prompt caching on the system block
        spec = spec.options(options);
        return ChatResponses.toOutcome(spec.call().chatResponse());
    }

    @Override
    public Flux<StreamChunk> stream(ChatRequest req) {
        // The provider reports token usage on (one of) the last chunks; remember the latest non-empty value.
        AtomicReference<Usage> usage = new AtomicReference<>();
        AtomicReference<String> finish = new AtomicReference<>();
        var spec = client.prompt();
        if (req.system() != null && !req.system().isBlank()) spec = spec.system(req.system());
        var options = options();
        if (req.maxTokens() != null) options.maxTokens(req.maxTokens());
        if (req.temperature() != null) options.temperature(req.temperature());
        if (req.jsonSchema() != null) options.outputSchema(req.jsonSchema());
        Flux<StreamChunk> pieces = spec.options(options).messages(toMessages(req.messages())).stream().chatResponse()
                .doOnNext(r -> {
                    if (r.getResult() != null && r.getResult().getMetadata() != null && r.getResult().getMetadata().getFinishReason() != null
                            && !r.getResult().getMetadata().getFinishReason().isBlank()) {
                        finish.set(r.getResult().getMetadata().getFinishReason());
                    }
                    if (r.getMetadata() != null && r.getMetadata().getUsage() != null
                            && r.getMetadata().getUsage().getTotalTokens() != null
                            && r.getMetadata().getUsage().getTotalTokens() > 0) {
                        usage.set(r.getMetadata().getUsage());
                    }
                })
                .filter(r -> r.getResult() != null && r.getResult().getOutput() != null
                        && r.getResult().getOutput().getText() != null
                        && !r.getResult().getOutput().getText().isEmpty())
                .map(r -> (StreamChunk) new StreamChunk.Text(r.getResult().getOutput().getText()));
        // Flux.defer: read the AtomicReference only after the pieces have finished.
        Flux<StreamChunk> usageChunk = Flux.defer(() -> {
            Usage u = usage.get();
            if (u == null) {
                log.debug("stream: provider sent no usage; skipping the usage chunk");
                return Flux.empty();
            }
            log.debug("stream: provider usage in={} out={}", u.getPromptTokens(), u.getCompletionTokens());
            return Flux.just(new StreamChunk.Usage(u.getPromptTokens(), u.getCompletionTokens()));
        });
        Flux<StreamChunk> stopChunk = Flux.defer(() -> req.jsonSchema() != null && finish.get() != null ? Flux.just(new StreamChunk.Stop(finish.get())) : Flux.empty());
        return pieces.concatWith(usageChunk).concatWith(stopChunk).doOnComplete(() -> log.debug("stream: provider finished the stream"));
    }

    @Override
    public String activeProvider() {
        return chatModel.getClass().getSimpleName();
    }

    private static List<Message> toMessages(List<Msg> messages) {
        return messages.stream()
                .map(m -> "assistant".equals(m.role()) ? (Message) new AssistantMessage(m.content()) : new UserMessage(m.content()))
                .toList();
    }
}
