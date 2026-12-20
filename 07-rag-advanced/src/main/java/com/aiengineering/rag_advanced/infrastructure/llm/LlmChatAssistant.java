package com.aiengineering.rag_advanced.infrastructure.llm;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.chat.Msg;
import com.aiengineering.rag_advanced.domain.model.GroundedPrompt;
import com.aiengineering.rag_advanced.domain.model.Reply;
import com.aiengineering.rag_advanced.domain.port.Assistant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * <b>Adapter</b>: sends the built prompt as one model request.
 * <ul>
 *   <li><b>What</b>: the system text and one user message. The retrieved chunks are already inside that text; the model gets no other
 *       access to the documents. Look at the request in the API journal's prompt section.</li>
 *   <li><b>Why no client here</b>: how the request travels (Spring AI, the JDK HttpClient or the official SDK, keys, retries) belongs to
 *       {@link LlmChat} in {@code 00-llm-engines}. It follows the engine switch, so the same prompt reaches the model on every engine.</li>
 *   <li><b>Answer length</b> is capped ({@code app.rag.max-answer-tokens}): a grounded answer is short, and the cap bounds the cost of one call.</li>
 * </ul>
 */
@Component
public class LlmChatAssistant implements Assistant {
    private final LlmChat llm;
    private final int maxAnswerTokens;

    public LlmChatAssistant(LlmChat llm, @Value("${app.rag.max-answer-tokens}") int maxAnswerTokens) {
        this.llm = llm;
        this.maxAnswerTokens = maxAnswerTokens;
    }

    @Override
    public Reply reply(GroundedPrompt prompt) {
        ChatOutcome out = llm.complete(new ChatRequest(prompt.system(), List.of(new Msg("user", prompt.user())), maxAnswerTokens));
        return new Reply(out.answer(), count(out.inputTokens()), count(out.outputTokens()), out.finishReason());
    }

    private static int count(Long tokens) {
        return tokens == null ? 0 : (int) Math.min(tokens, Integer.MAX_VALUE);
    }
}
