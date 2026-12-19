package com.aiengineering.llm_fundamentals.infrastructure.plain;

import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.model.StreamChunk;
import com.aiengineering.plainllm.MdcCarry;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import com.aiengineering.llm_fundamentals.domain.port.OpenAiChat;
import com.aiengineering.plainllm.OpenAiChatCompletions;
import org.springframework.stereotype.Component;

/** {@link OpenAiChat} through the framework-free {@code 00-plain-llm} client (JDK HttpClient to {@code /v1/chat/completions}). */
@Component
public class PlainOpenAiChat implements OpenAiChat {
    private final OpenAiChatCompletions client;

    public PlainOpenAiChat(OpenAiChatCompletions client) {
        this.client = client;
    }

    @Override
    public ChatOutcome call(String prompt, Double temperature, Double topP) {
        var r = client.send(prompt, temperature, topP);
        return new ChatOutcome(r.text(), r.inputTokens(), r.outputTokens(), r.stopReason());
    }

    @Override
    public Flux<StreamChunk> stream(String prompt, Double temperature, Double topP) {
        return Flux.<StreamChunk>create(MdcCarry.wrap(sink -> {
            try {
                var r = client.stream(prompt, temperature, topP, piece -> sink.next(new StreamChunk.Text(piece)));
                if (r.inputTokens() > 0 || r.outputTokens() > 0) sink.next(new StreamChunk.Usage(r.inputTokens(), r.outputTokens()));
                sink.complete();
            } catch (RuntimeException e) {
                sink.error(e);
            }
        })).subscribeOn(Schedulers.boundedElastic());   // MdcCarry: the worker thread needs the trace id, or the call is not traced
    }
}
