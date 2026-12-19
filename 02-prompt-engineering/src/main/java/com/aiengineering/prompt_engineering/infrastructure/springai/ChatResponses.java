package com.aiengineering.prompt_engineering.infrastructure.springai;

import com.aiengineering.prompt_engineering.domain.model.ChatOutcome;
import org.springframework.ai.chat.model.ChatResponse;

/** Turns Spring AI's {@code ChatResponse} into our domain {@link ChatOutcome}. Static and Spring-free, so it is easy to test. */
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
