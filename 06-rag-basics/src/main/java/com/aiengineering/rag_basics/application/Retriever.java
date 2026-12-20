package com.aiengineering.rag_basics.application;

import com.aiengineering.rag_basics.domain.model.Retrieval;
import com.aiengineering.rag_basics.domain.port.ChunkStore;
import com.aiengineering.rag_basics.domain.rule.Relevance;
import org.springframework.stereotype.Component;

/**
 * The "R" of RAG: the chunks closest to a question, with the decision which of them are good enough.
 * <ul>
 *   <li><b>How</b>: the store embeds the question and returns its {@code topK} nearest chunks ({@code ChunkStore.nearest});
 *       {@link Relevance} then marks those at or above the threshold as used.</li>
 *   <li><b>Cost</b>: one embedding call for the question. No chat model is involved, which makes retrieval the cheap thing to inspect
 *       first when an answer is wrong: if the right chunk is not among the hits, no prompt can fix it.</li>
 * </ul>
 */
@Component
public class Retriever {
    private final ChunkStore store;

    public Retriever(ChunkStore store) {
        this.store = store;
    }

    public Retrieval retrieve(String question, int topK, double threshold) {
        return Relevance.judge(question, topK, threshold, store.nearest(question, topK));
    }
}
