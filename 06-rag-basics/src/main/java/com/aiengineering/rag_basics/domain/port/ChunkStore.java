package com.aiengineering.rag_basics.domain.port;

import com.aiengineering.rag_basics.domain.model.DocumentInfo;
import com.aiengineering.rag_basics.domain.model.Scored;
import com.aiengineering.rag_basics.domain.model.StoredChunk;

import java.util.List;

/**
 * <b>Port</b>: where chunks and their vectors are kept, and the one place that can say which chunks are closest to a question.
 * <ul>
 *   <li><b>The store embeds</b>: {@link #add} turns every chunk text into a vector and {@link #nearest} does the same for the question,
 *       with the same embedding model. Chunks and question must be embedded by one model, or their vectors cannot be compared
 *       (module 05); keeping both calls behind this port is what guarantees it.</li>
 *   <li><b>No threshold here</b>: {@link #nearest} returns the closest {@code k} whatever their score. Deciding which are good enough is a
 *       rule of this module ({@code Relevance}), so the page can show the near misses too.</li>
 * </ul>
 */
public interface ChunkStore {
    /** "pgvector" or "memory". */
    String name();

    /** Embeds and stores the chunks. Either all are stored or the call fails. */
    void add(List<StoredChunk> chunks);

    /** The {@code k} stored chunks closest to the question, best first. A chunk scoring 0 or less (nothing in common at all) is never returned. */
    List<Scored> nearest(String question, int k);

    /** Every ingested document, by source name. */
    List<DocumentInfo> documents();

    /** The chunks of one document in order; empty when there is no such document. */
    List<StoredChunk> chunks(String source);

    /** Removes chunks by id. */
    void remove(List<String> ids);
}
