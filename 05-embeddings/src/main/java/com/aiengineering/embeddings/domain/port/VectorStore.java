package com.aiengineering.embeddings.domain.port;

import com.aiengineering.embeddings.domain.model.Entry;
import com.aiengineering.embeddings.domain.model.IndexInfo;

import java.util.List;
import java.util.Optional;

/**
 * <b>Port</b>: named collections of (text, vector). It only stores; the SEARCH is the rule {@code NearestNeighbours}, kept apart so you can
 * read it. A vector database (module 06 uses pgvector) is both in one, plus an index structure that avoids comparing every vector.
 */
public interface VectorStore {
    Optional<IndexInfo> info(String name);

    /** Creates the index on first use. Returns the entries it now holds. Texts already stored are skipped. */
    int add(String name, String model, int dimensions, List<String> texts, List<float[]> vectors);

    List<Entry> entries(String name);

    /** Returns how many items were removed; zero for an unknown name. */
    int delete(String name);

    List<IndexInfo> list();
}
