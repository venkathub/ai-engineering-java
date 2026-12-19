package com.aiengineering.llm.plain;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.plainllm.AnthropicMessages;
import com.aiengineering.plainllm.MessagesRequest;
import com.aiengineering.plainllm.Turn;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.aiengineering.plainllm.MdcCarry;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.util.List;

/**
 * The {@link LlmChat} port WITHOUT Spring AI: the {@code 00-plain-llm} toolkit speaks HTTP to Anthropic directly.
 * <ul>
 *   <li><b>What / Why</b>: the same behaviour as {@code SpringAiLlmChat}, so you can compare what the framework saves you and what it hides.</li>
 *   <li><b>When</b>: {@code app.llm.engine=plain}. <b>Which differences</b>: temperature is sent as given (the API may reject it for models that
 *       forbid it); no Spring AI advisor means the page's prompt x-ray is empty, but timing and token counters still appear (same observation name).</li>
 *   <li><b>How</b>: a streamed call runs on a blocking-friendly scheduler and pushes each piece into a {@link Flux}.</li>
 * </ul>
 */
@Component
public class PlainLlmChat implements LlmChat {
    private final AnthropicMessages client;
    private final int defaultMaxTokens;

    public PlainLlmChat(AnthropicMessages client, @Value("${spring.ai.anthropic.chat.options.max-tokens:4096}") int defaultMaxTokens) {
        this.client = client;
        this.defaultMaxTokens = defaultMaxTokens;
    }

    @Override
    public ChatOutcome complete(ChatRequest req) {
        var r = client.send(new MessagesRequest(req.system(), req.messages().stream().map(m -> new Turn(m.role(), m.content())).toList(),
                req.maxTokens() != null ? req.maxTokens() : defaultMaxTokens, req.temperature(), req.jsonSchema(), req.cache()));
        return new ChatOutcome(r.text(), r.inputTokens(), r.outputTokens(), r.stopReason(), r.cacheReadTokens(), r.cacheWriteTokens());
    }

    @Override
    public Flux<StreamChunk> stream(ChatRequest req) {
        return Flux.<StreamChunk>create(MdcCarry.wrap(sink -> {
            try {
                var r = client.stream(new MessagesRequest(req.system(), req.messages().stream().map(m -> new Turn(m.role(), m.content())).toList(),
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
        return "plain-java (direct HTTP)";
    }
}
