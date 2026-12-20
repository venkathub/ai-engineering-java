package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.Reply;
import com.aiengineering.rag_advanced.domain.model.Reranked;
import com.aiengineering.rag_advanced.domain.port.Assistant;
import com.aiengineering.rag_advanced.domain.rule.HelperPrompts;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Retrieval step "rerank", after the search: the model reads the candidates and scores each one against the question.
 * <ul>
 *   <li><b>The problem</b>: a search compares a question with each chunk separately and cheaply. It ranks "Shipping takes 3 to 5
 *       days" above the loyalty text for "Is delivery free?", because the words are closer, although only the second holds the answer.</li>
 *   <li><b>The fix</b>: fetch more candidates than needed, let a model that reads question and passage together score them 0 to 10,
 *       reorder, and keep the best few. Candidates below the minimum score are dropped, which is also a better "is this relevant at
 *       all" test than a similarity threshold.</li>
 *   <li><b>The cost</b>: one chat call that carries every candidate: the most expensive of the three helpers. A dedicated reranking
 *       model does the same faster and cheaper at scale; here the chat model is used so no further provider is needed.</li>
 *   <li><b>What it cannot do</b>: find a chunk the search did not return, or guess what "its" refers to. That is the rewrite step.</li>
 *   <li><b>The reply is not trusted</b>: it must be exactly one number per candidate, or the order is kept as it was.</li>
 * </ul>
 */
@Component
public class Reranker {
    private final Assistant assistant;

    public Reranker(Assistant assistant) {
        this.assistant = assistant;
    }

    public Reranked rerank(String question, List<String> passages) {
        Reply reply = assistant.reply(HelperPrompts.rerank(question, passages));
        return new Reranked(HelperPrompts.scores(reply == null ? null : reply.text(), passages.size()), reply == null ? 0 : reply.inputTokens(),
                reply == null ? 0 : reply.outputTokens());
    }
}
