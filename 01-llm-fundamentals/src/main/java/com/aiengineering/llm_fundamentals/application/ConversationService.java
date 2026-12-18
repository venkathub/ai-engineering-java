package com.aiengineering.llm_fundamentals.application;

import com.aiengineering.llm_fundamentals.domain.model.ChatOutcome;
import com.aiengineering.llm_fundamentals.domain.model.ChatRequest;
import com.aiengineering.llm_fundamentals.domain.model.ConversationReport;
import com.aiengineering.llm_fundamentals.domain.model.ConversationRequest;
import com.aiengineering.llm_fundamentals.domain.port.LlmChat;
import com.aiengineering.llm_fundamentals.domain.rule.ConversationPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Sends a conversation YOU assemble: system prompt, user turns, assistant turns, optional per-request max-tokens.
 *
 * <ul>
 *   <li><b>Why</b>: the roles and max-tokens concepts can only be learned by changing them. It also shows the model is
 *       stateless: it only knows what you resend.</li>
 *   <li><b>Who</b>: callers are untrusted, so {@link ConversationPolicy} validates everything before any provider is called.</li>
 * </ul>
 */
@Service
public class ConversationService {
    private static final Logger log = LoggerFactory.getLogger(ConversationService.class);

    private final LlmChat llm;

    public ConversationService(LlmChat llm) {
        this.llm = llm;
    }

    public ConversationReport run(ConversationRequest req) {
        ConversationPolicy.validate(req);
        log.debug("conversation: system={} chars, {} messages, maxTokens={}",
                req.system() == null ? 0 : req.system().length(), req.messages().size(), req.maxTokens());
        ChatOutcome o = llm.complete(new ChatRequest(req.system(), req.messages(), req.maxTokens(), null));
        log.debug("conversation: finish={} in={} out={} answerChars={}", o.finishReason(), o.inputTokens(), o.outputTokens(), o.answer().length());
        return new ConversationReport(o.answer(), o.inputTokens(), o.outputTokens(), o.finishReason(), req.maxTokens());
    }
}
