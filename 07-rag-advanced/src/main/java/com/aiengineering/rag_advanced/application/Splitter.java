package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.ChunkOptions;
import com.aiengineering.rag_advanced.domain.model.ChunkStrategy;
import com.aiengineering.rag_advanced.domain.model.Piece;
import com.aiengineering.rag_advanced.domain.rule.Chunking;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Ingestion step "split": one text becomes pieces, by the chosen strategy. The rule itself is {@link Chunking}; this bean exists so
 * the step is a line of its own in the API journal. It calls no model and costs nothing.
 */
@Component
public class Splitter {
    public List<Piece> split(String text, ChunkStrategy strategy, ChunkOptions options, int childSize) {
        return Chunking.split(text, strategy, options, childSize);
    }
}
