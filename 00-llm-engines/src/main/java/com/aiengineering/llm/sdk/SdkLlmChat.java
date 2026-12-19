package com.aiengineering.llm.sdk;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.plainllm.MessagesRequest;
import com.aiengineering.plainllm.Turn;
import com.aiengineering.sdkllm.AnthropicSdk;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.aiengineering.plainllm.MdcCarry;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.util.List;

/**
 * The {@link LlmChat} port through the OFFICIAL Anthropic Java SDK (no Spring AI). Selected with {@code app.llm.engine=sdk} or at runtime.
 * <ul>
 *   <li><b>Compared with plain Java</b>: the SDK builds the typed request, parses the reply and retries 429/5xx for you.</li>
 *   <li><b>Compared with Spring AI</b>: no advisors, no prompt x-ray, one provider. Like the plain engine, temperature IS sent as given
 *       (Spring AI drops it for Claude Sonnet 5.x), so a model that forbids it answers 502.</li>
 * </ul>
 */
@Component
public class SdkLlmChat implements LlmChat {
    private final AnthropicSdk sdk;
    private final int defaultMaxTokens;

    public SdkLlmChat(AnthropicSdk sdk, @Value("${spring.ai.anthropic.chat.options.max-tokens:4096}") int defaultMaxTokens) {
        this.sdk = sdk;
        this.defaultMaxTokens = defaultMaxTokens;
    }

    @Override
    public ChatOutcome complete(ChatRequest req) {
        var r = sdk.send(new MessagesRequest(req.system(), req.messages().stream().map(m -> new Turn(m.role(), m.content())).toList(),
                req.maxTokens() != null ? req.maxTokens() : defaultMaxTokens, req.temperature(), req.jsonSchema(), req.cache()));
        return new ChatOutcome(r.text(), r.inputTokens(), r.outputTokens(), r.stopReason(), r.cacheReadTokens(), r.cacheWriteTokens());
    }

    @Override
    public Flux<StreamChunk> stream(ChatRequest req) {
        return Flux.<StreamChunk>create(MdcCarry.wrap(sink -> {
            try {
                var r = sdk.stream(new MessagesRequest(req.system(), req.messages().stream().map(m -> new Turn(m.role(), m.content())).toList(),
                                req.maxTokens() != null ? req.maxTokens() : defaultMaxTokens, req.temperature(), req.jsonSchema(), req.cache()),
                        piece -> sink.next(new StreamChunk.Text(piece)));
                if (r.inputTokens() > 0 || r.outputTokens() > 0) sink.next(new StreamChunk.Usage(r.inputTokens(), r.outputTokens()));
                if (req.jsonSchema() != null) sink.next(new StreamChunk.Stop(r.stopReason()));
                sink.complete();
            } catch (RuntimeException e) {
                sink.error(e);
            }
        })).subscribeOn(Schedulers.boundedElastic());   // MdcCarry: the worker thread needs the trace id, or the call is not traced
    }

    @Override
    public String activeProvider() {
        return "anthropic-sdk (official Java SDK)";
    }
}
