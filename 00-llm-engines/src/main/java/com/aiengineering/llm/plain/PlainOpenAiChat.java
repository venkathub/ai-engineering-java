package com.aiengineering.llm.plain;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.plainllm.MdcCarry;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import com.aiengineering.llm.chat.OpenAiChat;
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
    public ChatOutcome complete(com.aiengineering.llm.chat.ChatRequest req) {
        var r = client.chat(request(req));
        return new ChatOutcome(r.text(), r.inputTokens(), r.outputTokens(), r.stopReason(), r.cacheReadTokens(), r.cacheWriteTokens());
    }

    @Override
    public Flux<StreamChunk> stream(com.aiengineering.llm.chat.ChatRequest req) {
        return Flux.<StreamChunk>create(MdcCarry.wrap(sink -> {
            try {
                var r = client.chatStream(request(req), piece -> sink.next(new StreamChunk.Text(piece)));
                if (r.inputTokens() > 0 || r.outputTokens() > 0) sink.next(new StreamChunk.Usage(r.inputTokens(), r.outputTokens()));
                if (req.jsonSchema() != null) sink.next(new StreamChunk.Stop(r.stopReason()));
                sink.complete();
            } catch (RuntimeException e) {
                sink.error(e);
            }
        })).subscribeOn(Schedulers.boundedElastic());
    }

    private static com.aiengineering.plainllm.MessagesRequest request(com.aiengineering.llm.chat.ChatRequest req) {
        return new com.aiengineering.plainllm.MessagesRequest(req.system(),
                req.messages().stream().map(m -> new com.aiengineering.plainllm.Turn(m.role(), m.content())).toList(),
                req.maxTokens() != null ? req.maxTokens() : 4096, req.temperature(), req.jsonSchema(), req.cache());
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
