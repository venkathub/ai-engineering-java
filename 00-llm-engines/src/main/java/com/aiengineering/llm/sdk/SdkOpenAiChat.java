package com.aiengineering.llm.sdk;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.StreamChunk;
import com.aiengineering.plainllm.MdcCarry;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import com.aiengineering.llm.chat.OpenAiChat;
import com.aiengineering.sdkllm.OpenAiSdk;
import org.springframework.stereotype.Component;

/** {@link OpenAiChat} through the OFFICIAL OpenAI Java SDK ({@code 00-sdk-llm}): typed request and response, SDK retries. */
@Component
public class SdkOpenAiChat implements OpenAiChat {
    private final OpenAiSdk sdk;

    public SdkOpenAiChat(OpenAiSdk sdk) {
        this.sdk = sdk;
    }

    @Override
    public ChatOutcome call(String prompt, Double temperature, Double topP) {
        var r = sdk.send(prompt, temperature, topP);
        return new ChatOutcome(r.text(), r.inputTokens(), r.outputTokens(), r.stopReason());
    }

    @Override
    public ChatOutcome complete(com.aiengineering.llm.chat.ChatRequest req) {
        var r = sdk.chat(request(req));
        return new ChatOutcome(r.text(), r.inputTokens(), r.outputTokens(), r.stopReason(), r.cacheReadTokens(), r.cacheWriteTokens());
    }

    @Override
    public Flux<StreamChunk> stream(com.aiengineering.llm.chat.ChatRequest req) {
        return Flux.<StreamChunk>create(MdcCarry.wrap(sink -> {
            try {
                var r = sdk.chatStream(request(req), piece -> sink.next(new StreamChunk.Text(piece)));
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
                var r = sdk.stream(prompt, temperature, topP, piece -> sink.next(new StreamChunk.Text(piece)));
                if (r.inputTokens() > 0 || r.outputTokens() > 0) sink.next(new StreamChunk.Usage(r.inputTokens(), r.outputTokens()));
                sink.complete();
            } catch (RuntimeException e) {
                sink.error(e);
            }
        })).subscribeOn(Schedulers.boundedElastic());   // MdcCarry: the worker thread needs the trace id, or the call is not traced
    }
}
