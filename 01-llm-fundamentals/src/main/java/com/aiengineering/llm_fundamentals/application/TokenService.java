package com.aiengineering.llm_fundamentals.application;

import com.aiengineering.llm_fundamentals.domain.model.ChatRequest;
import com.aiengineering.llm_fundamentals.domain.model.TokenCount;
import com.aiengineering.llm_fundamentals.domain.model.UsageReport;
import com.aiengineering.llm_fundamentals.domain.port.LlmChat;
import com.aiengineering.llm_fundamentals.domain.port.TokenCounter;
import com.aiengineering.llm_fundamentals.domain.rule.ConversationPolicy;
import com.aiengineering.llm_fundamentals.domain.rule.Inputs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Tokens: what a call used (real run) and what a text would use (free count).
 *
 * <ul>
 *   <li><b>Why</b>: tokens are the unit of cost and of the context window; you can only reason about both once you can see them.</li>
 *   <li><b>How</b>: {@link #usage} runs the model and reports the provider's counts (no system prompt, so only your text is counted);
 *       {@link #count} asks the provider's counting endpoint, which generates nothing and costs nothing.</li>
 * </ul>
 */
@Service
public class TokenService {
    private static final Logger log = LoggerFactory.getLogger(TokenService.class);

    private final LlmChat llm;
    private final TokenCounter counter;

    public TokenService(LlmChat llm, TokenCounter counter) {
        this.llm = llm;
        this.counter = counter;
    }

    public UsageReport usage(String prompt) {
        Inputs.question(prompt, Inputs.QUESTION_CHAT);
        var o = llm.complete(ChatRequest.ofUser(null, prompt));
        log.debug("usage: promptTokens={} completionTokens={} (you pay for both)", o.inputTokens(), o.outputTokens());
        return new UsageReport(o.answer(), o.inputTokens(), o.outputTokens(), o.totalTokens());
    }

    public TokenCount count(String system, String text) {
        String t = text == null ? "" : text;
        String s = system == null ? "" : system;
        if (t.isBlank()) return new TokenCount(0, 0);
        if (t.length() > Inputs.COUNT_TEXT || s.length() > ConversationPolicy.MAX_SYSTEM) {
            throw new IllegalArgumentException("Text is too long for the lab (" + Inputs.COUNT_TEXT + " characters max).");
        }
        return new TokenCount(counter.count(s, t), t.length());
    }
}
