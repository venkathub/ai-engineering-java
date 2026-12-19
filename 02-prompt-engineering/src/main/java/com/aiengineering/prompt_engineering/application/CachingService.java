package com.aiengineering.prompt_engineering.application;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.llm.chat.Msg;
import com.aiengineering.prompt_engineering.domain.model.CacheResult;
import com.aiengineering.prompt_engineering.domain.model.Usage;
import com.aiengineering.prompt_engineering.domain.port.TemplateStore;
import com.aiengineering.prompt_engineering.domain.rule.Inputs;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * <b>Prompt caching</b>: a long system prompt (the support handbook, about 2,000 tokens) is identical on every call, so the provider can reuse it.
 * <ul>
 *   <li><b>How</b>: with {@code cache} the request asks for caching; the provider writes the prefix to a short-lived cache on the first call and reads it
 *       on later calls with the same prefix. Reads cost much less than normal input tokens (see the provider's pricing page for the exact factor).</li>
 *   <li><b>Limits</b>: the prompt must reach the model's minimum length or nothing is cached, silently. The cache expires (5 minutes by default), and
 *       any change in the cached prefix, even one character, is a new entry. The counters in the result are the only proof that it worked.</li>
 * </ul>
 */
@Service
public class CachingService {
    static final String POLICY = "support-policy";
    /** Output cap. Current Claude models spend part of it on hidden reasoning: at 300 a live test cut the answer after 14 words. */
    static final int ANSWER_TOKENS = 1000;

    private final LlmChat llm;
    private final TemplateStore store;

    public CachingService(LlmChat llm, TemplateStore store) {
        this.llm = llm;
        this.store = store;
    }

    public CacheResult ask(String question, boolean cache) {
        Inputs.text(question, Inputs.QUESTION_MAX);
        var request = new ChatRequest(store.load(POLICY), List.of(new Msg("user", question)), ANSWER_TOKENS);   // room for hidden reasoning as well as the answer
        ChatOutcome out = llm.complete(cache ? request.withCache() : request);
        Usage usage = Usage.of(out);
        long read = out.cacheReadTokens() == null ? 0 : out.cacheReadTokens();
        long write = out.cacheWriteTokens() == null ? 0 : out.cacheWriteTokens();
        String note = note(cache, read, write) + ("max_tokens".equals(out.finishReason()) ? " The answer was cut off at the output limit." : "");
        return new CacheResult(out.answer() == null ? "" : out.answer().strip(), usage, read, write, usage.inputTokens() + read + write, cache, note);
    }

    /** The note follows the COUNTERS, not the request: OpenAI caches long prompts by itself, so a hit can happen when nobody asked for one. */
    private static String note(boolean requested, long read, long write) {
        if (read > 0) {
            return "Cache HIT: " + read + " prompt tokens were read from the cache instead of being processed again."
                    + (requested ? "" : " Nobody asked for it: this provider caches long repeated prompts by itself (Claude only caches when asked).");
        }
        if (write > 0) return "Cache WRITE: " + write + " prompt tokens were stored. Send the same request again within the cache lifetime to see a hit.";
        if (!requested) return "Caching was not asked for: the whole prompt was read at the normal input price.";
        return "Caching was asked for, but this call neither read nor stored anything. That is normal on the FIRST call to a provider that caches by itself "
                + "(OpenAI, OpenCode, AICredits report no write counter, so the first call looks like this): send the same request again and it should hit. "
                + "If a repeat also shows nothing, the prompt may be shorter than the model's minimum, or the provider did not reuse a stored prefix "
                + "(automatic caches are best effort: a repeat can land on a server without it).";
    }
}
