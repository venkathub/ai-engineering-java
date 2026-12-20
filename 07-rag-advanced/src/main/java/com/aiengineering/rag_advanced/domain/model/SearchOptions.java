package com.aiengineering.rag_advanced.domain.model;

import java.util.List;

/**
 * One retrieval, fully decided: every value has been checked and every default filled in.
 *
 * @param tenant    whose documents are searched; never optional
 * @param source    limit the search to one document, or null for all of the tenant's
 * @param history   earlier lines of the conversation, oldest first; only used by the rewrite step
 * @param rewrite   turn a follow-up question into a standalone one before searching (one model call, when there is history)
 * @param expand    also search with this many other wordings of the question (one model call); 0 = off
 * @param rerank    let the model score the candidates and reorder them (one model call)
 * @param topK      how many passages go into the prompt
 * @param threshold minimum cosine similarity for a vector hit to count at all
 */
public record SearchOptions(String tenant, String source, String question, List<String> history, SearchMode mode, boolean rewrite, int expand, boolean rerank,
                            int topK, double threshold) {
    public SearchOptions {
        history = List.copyOf(history);
    }

    /** The same question as module 06 would search it: vectors only, no extra step. */
    public SearchOptions basic() {
        return new SearchOptions(tenant, source, question, history, SearchMode.VECTOR, false, 0, false, topK, threshold);
    }
}
