package com.aiengineering.chat_memory.infrastructure.llm;

import com.aiengineering.chat_memory.domain.model.Reply;
import com.aiengineering.chat_memory.domain.model.ReplyChunk;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.model.Usage;
import com.aiengineering.chat_memory.domain.port.Assistant;
import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.chat.Msg;
import com.aiengineering.llm.chat.StreamChunk;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>Adapter</b>: turns this module's {@link Turn}s into the message list of one model request.
 * <ul>
 *   <li><b>What</b>: every turn becomes one {@code {"role": "user" | "assistant", "content": ...}} entry, in order. That list IS the memory the
 *       model has for this call; look at it in the API journal's prompt section.</li>
 *   <li><b>Why no client here</b>: how the request travels (Spring AI, the JDK HttpClient or the official SDK, keys, retries) belongs to
 *       {@link LlmChat} in {@code 00-llm-engines}. It follows the engine switch, so the same history reaches the model on all three engines.</li>
 *   <li><b>Streaming</b>: text pieces are passed on as they arrive and also collected; when the stream ends, one {@link ReplyChunk.Done}
 *       carries the whole text and the token counts, which is what gets saved.</li>
 * </ul>
 */
@Component
public class LlmChatAssistant implements Assistant {
    private final LlmChat llm;

    public LlmChatAssistant(LlmChat llm) {
        this.llm = llm;
    }

    @Override
    public Reply reply(String system, List<Turn> messages) {
        ChatOutcome out = llm.complete(request(system, messages));
        return new Reply(out.answer(), new Usage(out.inputTokens() == null ? 0 : out.inputTokens(), out.outputTokens() == null ? 0 : out.outputTokens()),
                out.finishReason());
    }

    @Override
    public Flux<ReplyChunk> stream(String system, List<Turn> messages) {
        return Flux.defer(() -> {
            StringBuilder text = new StringBuilder();
            AtomicReference<Usage> usage = new AtomicReference<>(Usage.NONE);
            AtomicReference<String> stop = new AtomicReference<>();
            Flux<ReplyChunk> pieces = llm.stream(request(system, messages)).concatMap(chunk -> switch (chunk) {
                case StreamChunk.Text t -> { text.append(t.text()); yield Flux.<ReplyChunk>just(new ReplyChunk.Text(t.text())); }
                case StreamChunk.Usage u -> { usage.set(new Usage(u.in(), u.out())); yield Flux.<ReplyChunk>empty(); }
                case StreamChunk.Stop s -> { stop.set(s.reason() == null ? null : s.reason().toLowerCase(java.util.Locale.ROOT)); yield Flux.<ReplyChunk>empty(); }
            });
            return pieces.concatWith(Flux.defer(() -> Flux.just(new ReplyChunk.Done(new Reply(text.toString(), usage.get(), stop.get())))));
        });
    }

    private static ChatRequest request(String system, List<Turn> messages) {
        return new ChatRequest(system, messages.stream().map(t -> new Msg(t.role().wire(), t.text())).toList(), null);
    }
}
