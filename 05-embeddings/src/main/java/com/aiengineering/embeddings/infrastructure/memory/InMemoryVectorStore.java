package com.aiengineering.embeddings.infrastructure.memory;

import com.aiengineering.embeddings.domain.model.Entry;
import com.aiengineering.embeddings.domain.model.IndexInfo;
import com.aiengineering.embeddings.domain.port.VectorStore;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The indexes, in this JVM's memory: gone on restart, not shared between instances. Enough to see what a vector store holds: per item a
 * text and {@code dimensions} floats (4 bytes each, so 1536 dimensions are about 6 KB per text before any index structure).
 * One lock for everything: simple, and correct for a lab's load.
 */
@Component
public class InMemoryVectorStore implements VectorStore {
    private record Index(String model, int dimensions, List<Entry> entries) {}

    private final Map<String, Index> indexes = new LinkedHashMap<>();

    @Override
    public synchronized Optional<IndexInfo> info(String name) {
        Index i = indexes.get(name);
        return i == null ? Optional.empty() : Optional.of(info(name, i));
    }

    @Override
    public synchronized int add(String name, String model, int dimensions, List<String> texts, List<float[]> vectors) {
        if (texts.size() != vectors.size()) throw new IllegalStateException("Each text needs exactly one vector.");
        Index index = indexes.computeIfAbsent(name, n -> new Index(model, dimensions, new ArrayList<>()));
        if (!index.model().equals(model) || index.dimensions() != dimensions) {
            throw new IllegalStateException("Index " + name + " holds " + index.model() + "/" + index.dimensions() + " vectors, not " + model + "/" + dimensions + ".");
        }
        for (int i = 0; i < texts.size(); i++) {
            String text = texts.get(i);
            float[] vector = vectors.get(i);
            if (vector.length != dimensions) throw new IllegalStateException("A vector has " + vector.length + " dimensions, the index needs " + dimensions + ".");
            if (index.entries().stream().noneMatch(e -> e.text().equals(text))) index.entries().add(new Entry(index.entries().size() + 1, text, vector.clone()));
        }
        return index.entries().size();
    }

    @Override
    public synchronized List<Entry> entries(String name) {
        Index i = indexes.get(name);
        return i == null ? List.of() : List.copyOf(i.entries());
    }

    @Override
    public synchronized int delete(String name) {
        Index i = indexes.remove(name);
        return i == null ? 0 : i.entries().size();
    }

    @Override
    public synchronized List<IndexInfo> list() {
        return indexes.entrySet().stream().map(e -> info(e.getKey(), e.getValue())).toList();
    }

    private static IndexInfo info(String name, Index i) {
        return new IndexInfo(name, i.model(), i.dimensions(), i.entries().size(), (long) i.entries().size() * i.dimensions() * Float.BYTES);
    }
}
