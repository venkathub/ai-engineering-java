package com.aiengineering.chat_memory.infrastructure.llm;

import com.aiengineering.chat_memory.domain.model.Reply;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.model.Usage;
import com.aiengineering.chat_memory.domain.port.Assistant;
import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.chat.Msg;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * <b>Adapter</b>: turns this module's {@link Turn}s into the message list of one model request.
 * <ul>
 *   <li><b>What</b>: every turn becomes one {@code {"role": "user" | "assistant", "content": ...}} entry, in order. That list IS the memory the
 *       model has for this call; look at it in the API journal's prompt section.</li>
 *   <li><b>Why no client here</b>: how the request travels (Spring AI, the JDK HttpClient or the official SDK, keys, retries) belongs to
 *       {@link LlmChat} in {@code 00-llm-engines}. It follows the engine switch, so the same history reaches the model on all three engines.</li>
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
        List<Msg> wire = messages.stream().map(t -> new Msg(t.role().wire(), t.text())).toList();
        ChatOutcome out = llm.complete(new ChatRequest(system, wire, null));
        return new Reply(out.answer(), new Usage(out.inputTokens() == null ? 0 : out.inputTokens(), out.outputTokens() == null ? 0 : out.outputTokens()),
                out.finishReason());
    }
}
