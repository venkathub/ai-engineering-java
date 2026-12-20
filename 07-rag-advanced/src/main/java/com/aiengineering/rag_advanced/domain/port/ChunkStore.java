package com.aiengineering.rag_advanced.domain.port;

import com.aiengineering.rag_advanced.domain.model.DocumentInfo;
import com.aiengineering.rag_advanced.domain.model.Scored;
import com.aiengineering.rag_advanced.domain.model.StoredChunk;

import java.util.List;

/**
 * <b>Port</b>: where chunks are kept and searched. The application never sees SQL, vectors or Spring AI.
 * <ul>
 *   <li><b>Two searches over the same rows</b>: {@link #vector} compares meanings (one embedding call for the query),
 *       {@link #keyword} compares words (no model at all).</li>
 *   <li><b>The tenant is part of every read</b>: there is no method that searches or lists across tenants. The filter is applied by
 *       the store, inside its query, so a chunk of another tenant is never even a candidate. Filtering the results afterwards would
 *       be too late: the other tenant's chunks would already have taken places in the top {@code k}.</li>
 *   <li>{@code source} narrows a search to one document; null means all of the tenant's documents.</li>
 * </ul>
 */
public interface ChunkStore {
    String name();

    /** Embeds every chunk text and stores it. Either all are stored or the call fails. */
    void add(List<StoredChunk> chunks);

    /** The {@code k} chunks closest in meaning, best first, with their cosine similarity. A chunk scoring 0 is never returned. */
    List<Scored> vector(String tenant, String source, String query, int k);

    /** The {@code k} chunks that share the most words with the query, best first. A chunk sharing none is never returned. */
    List<Scored> keyword(String tenant, String source, String query, int k);

    List<DocumentInfo> documents(String tenant);

    /** The chunks of one document, by index. Empty when the tenant has no such source. */
    List<StoredChunk> chunks(String tenant, String source);

    void remove(List<String> ids);
}
