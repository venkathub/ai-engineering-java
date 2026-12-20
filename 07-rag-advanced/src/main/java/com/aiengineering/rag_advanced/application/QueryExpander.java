package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.Expanded;
import com.aiengineering.rag_advanced.domain.model.Reply;
import com.aiengineering.rag_advanced.domain.port.Assistant;
import com.aiengineering.rag_advanced.domain.rule.HelperPrompts;
import org.springframework.stereotype.Component;

/**
 * Retrieval step "expand", before the search: the question is also searched in other wordings (multi-query).
 * <ul>
 *   <li><b>The problem</b>: a question is one way of saying something, and the document may say it another way.</li>
 *   <li><b>The fix</b>: one model call writes a few other wordings. Each is searched, and the result lists are merged by rank, so a
 *       chunk that several wordings find rises.</li>
 *   <li><b>The cost</b>: one chat call, plus one more search (and embedding call) per wording. It helps vague questions and can hurt
 *       precise ones, when a wording drifts away from what was asked. Measure before leaving it on.</li>
 *   <li>The original question is always searched too, and is first in the list.</li>
 * </ul>
 */
@Component
public class QueryExpander {
    private final Assistant assistant;

    public QueryExpander(Assistant assistant) {
        this.assistant = assistant;
    }

    public Expanded expand(String question, int count) {
        Reply reply = assistant.reply(HelperPrompts.expand(question, count));
        return new Expanded(question, HelperPrompts.queries(reply == null ? null : reply.text(), question, count), reply == null ? 0 : reply.inputTokens(),
                reply == null ? 0 : reply.outputTokens());
    }
}
