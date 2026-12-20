package com.aiengineering.rag_basics.application;

import com.aiengineering.rag_basics.domain.model.Chunk;
import com.aiengineering.rag_basics.domain.model.ChunkOptions;
import com.aiengineering.rag_basics.domain.rule.Chunker;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Ingestion step "split": one text becomes chunks. The rule itself is {@link Chunker}; this bean exists so the step is a line of its own
 * in the API journal, between reading the document and storing its chunks. It calls no model and costs nothing.
 */
@Component
public class Splitter {
    public List<Chunk> split(String text, ChunkOptions options) {
        return Chunker.split(text, options);
    }
}
