package com.aiengineering.llm_fundamentals.infrastructure.springai;

import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import org.springframework.ai.chat.model.ChatResponse;

/** Turns a Spring AI {@link ChatResponse} into the domain's {@link ChatOutcome}, tolerating missing pieces. */
public final class ChatResponses {
    private ChatResponses() {}

    public static ChatOutcome toOutcome(ChatResponse r) {
        String text = r.getResult() == null || r.getResult().getOutput() == null || r.getResult().getOutput().getText() == null
                ? "" : r.getResult().getOutput().getText();
        var u = r.getMetadata() == null ? null : r.getMetadata().getUsage();
        String finish = r.getResult() == null || r.getResult().getMetadata() == null ? null : r.getResult().getMetadata().getFinishReason();
        return new ChatOutcome(text, u == null ? null : toLong(u.getPromptTokens()), u == null ? null : toLong(u.getCompletionTokens()), finish);
    }

    private static Long toLong(Integer i) {
        return i == null ? null : i.longValue();
    }
}
