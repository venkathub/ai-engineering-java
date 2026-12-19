package com.aiengineering.llm.springai;

import com.aiengineering.llm.chat.ChatOutcome;
import org.springframework.ai.chat.model.ChatResponse;

/** Turns a Spring AI {@link ChatResponse} into the domain's {@link ChatOutcome}, tolerating missing pieces. */
public final class ChatResponses {
    private ChatResponses() {}

    public static ChatOutcome toOutcome(ChatResponse r) {
        String text = r.getResult() == null || r.getResult().getOutput() == null || r.getResult().getOutput().getText() == null
                ? "" : r.getResult().getOutput().getText();
        var u = r.getMetadata() == null ? null : r.getMetadata().getUsage();
        String finish = r.getResult() == null || r.getResult().getMetadata() == null ? null : r.getResult().getMetadata().getFinishReason();
        Long in = u == null ? null : toLong(u.getPromptTokens());
        Long cacheRead = null, cacheWrite = null;
        if (u != null && u.getNativeUsage() instanceof com.anthropic.models.messages.Usage au) {   // Anthropic's own counters ride along as the native usage
            cacheRead = au.cacheReadInputTokens().orElse(null);
            cacheWrite = au.cacheCreationInputTokens().orElse(null);
            // Spring AI's "prompt tokens" ALREADY include the cached ones, while the raw API (and the plain and sdk engines) report only the uncached part.
            // Use Anthropic's own figure so all three engines mean the same thing; without caching the two numbers are equal.
            in = au.inputTokens();
        }
        if (u != null && u.getNativeUsage() instanceof com.openai.models.completions.CompletionUsage ou) {   // OpenAI: prompt tokens include the cached ones
            cacheRead = ou.promptTokensDetails().flatMap(d -> d.cachedTokens()).orElse(null);
            in = uncachedInput(u);
        }
        return new ChatOutcome(text, in, u == null ? null : toLong(u.getCompletionTokens()), finish, cacheRead, cacheWrite);
    }

    /** OpenAI's prompt tokens minus the cached ones (the meaning "input tokens" has on every engine here). */
    public static long uncachedInput(org.springframework.ai.chat.metadata.Usage u) {
        long prompt = u.getPromptTokens() == null ? 0 : u.getPromptTokens();
        if (u.getNativeUsage() instanceof com.openai.models.completions.CompletionUsage ou) {
            prompt -= ou.promptTokensDetails().flatMap(d -> d.cachedTokens()).orElse(0L);
        }
        return Math.max(0, prompt);
    }

    private static Long toLong(Integer i) {
        return i == null ? null : i.longValue();
    }
}
