package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.GroundedPrompt;
import com.aiengineering.rag_advanced.domain.model.Reply;
import com.aiengineering.rag_advanced.domain.model.Rewritten;
import com.aiengineering.rag_advanced.domain.port.Assistant;
import com.aiengineering.rag_advanced.domain.rule.HelperPrompts;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Retrieval step "rewrite", before any search: a follow-up question is made to stand on its own.
 * <ul>
 *   <li><b>The problem</b>: "How long is its warranty?" is searched as typed. The store has never seen the conversation, so "its"
 *       means nothing and the search returns every warranty text there is. The right chunk was fourth in this module's measurement.</li>
 *   <li><b>The fix</b>: one model call reads the last lines of the conversation and returns "How long is the warranty of the
 *       Trailhead 2 tent?". That question finds the right chunk first.</li>
 *   <li><b>The cost</b>: one extra chat call per question, before anything is searched. Without history there is nothing to resolve,
 *       so no call is made.</li>
 *   <li><b>The reply is not trusted</b>: only its first line is taken, and an empty or very long one means the question is kept as typed.</li>
 * </ul>
 */
@Component
public class QueryRewriter {
    private final Assistant assistant;

    public QueryRewriter(Assistant assistant) {
        this.assistant = assistant;
    }

    public Rewritten rewrite(String question, List<String> history) {
        if (history.isEmpty()) return new Rewritten(question, question, false, false, 0, 0);
        GroundedPrompt prompt = HelperPrompts.rewrite(question, history);
        Reply reply = assistant.reply(prompt);
        String standalone = HelperPrompts.standalone(reply == null ? null : reply.text(), question);
        return new Rewritten(question, standalone, !standalone.equals(question), true, reply == null ? 0 : reply.inputTokens(), reply == null ? 0 : reply.outputTokens());
    }
}
