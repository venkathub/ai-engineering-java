package com.aiengineering.rag_advanced.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The module's settings ({@code app.rag.*} in application.yml), checked once at start-up so a wrong value stops the app with a message
 * that names the property instead of failing on some later request.
 */
@Component
public final class RagDefaults {
    private final int chunkSize;
    private final int overlap;
    private final int childSize;
    private final int topK;
    private final int candidates;
    private final double threshold;
    private final int expand;
    private final int rerankMin;
    private final int maxDocuments;
    private final int maxChunksPerDocument;

    public RagDefaults(@Value("${app.rag.chunk-size}") int chunkSize, @Value("${app.rag.overlap}") int overlap, @Value("${app.rag.child-size}") int childSize,
                       @Value("${app.rag.top-k}") int topK, @Value("${app.rag.candidates}") int candidates, @Value("${app.rag.threshold}") double threshold,
                       @Value("${app.rag.expand}") int expand, @Value("${app.rag.rerank-min}") int rerankMin,
                       @Value("${app.rag.max-documents}") int maxDocuments, @Value("${app.rag.max-chunks-per-document}") int maxChunksPerDocument) {
        if (chunkSize < 100 || chunkSize > 2000) throw new IllegalStateException("app.rag.chunk-size must be 100 to 2000, not " + chunkSize + ".");
        if (overlap < 0 || overlap > chunkSize / 2) throw new IllegalStateException("app.rag.overlap must be 0 to half of app.rag.chunk-size, not " + overlap + ".");
        if (childSize < 100 || childSize > chunkSize) throw new IllegalStateException("app.rag.child-size must be 100 to app.rag.chunk-size, not " + childSize + ".");
        if (topK < 1 || topK > 8) throw new IllegalStateException("app.rag.top-k must be 1 to 8, not " + topK + ".");
        if (candidates < topK || candidates > 20) throw new IllegalStateException("app.rag.candidates must be app.rag.top-k to 20, not " + candidates + ".");
        if (Double.isNaN(threshold) || threshold < 0 || threshold > 1) throw new IllegalStateException("app.rag.threshold must be 0 to 1, not " + threshold + ".");
        if (expand < 1 || expand > 3) throw new IllegalStateException("app.rag.expand must be 1 to 3, not " + expand + ".");
        if (rerankMin < 0 || rerankMin > 10) throw new IllegalStateException("app.rag.rerank-min must be 0 to 10, not " + rerankMin + ".");
        if (maxDocuments < 1) throw new IllegalStateException("app.rag.max-documents must be at least 1, not " + maxDocuments + ".");
        if (maxChunksPerDocument < 1) throw new IllegalStateException("app.rag.max-chunks-per-document must be at least 1, not " + maxChunksPerDocument + ".");
        this.chunkSize = chunkSize;
        this.overlap = overlap;
        this.childSize = childSize;
        this.topK = topK;
        this.candidates = candidates;
        this.threshold = threshold;
        this.expand = expand;
        this.rerankMin = rerankMin;
        this.maxDocuments = maxDocuments;
        this.maxChunksPerDocument = maxChunksPerDocument;
    }

    public int chunkSize() { return chunkSize; }
    public int overlap() { return overlap; }
    public int childSize() { return childSize; }
    /** How many passages go into the prompt. */
    public int topK() { return topK; }
    /** How many chunks each search returns and how many are given to the reranker: wider than {@code topK}, so a later stage has something to choose from. */
    public int candidates() { return candidates; }
    public double threshold() { return threshold; }
    /** How many other wordings the expand step asks for when a request only says "expand". */
    public int expand() { return expand; }
    /** A candidate the reranker scores below this is not used. */
    public int rerankMin() { return rerankMin; }
    /** Per tenant. */
    public int maxDocuments() { return maxDocuments; }
    public int maxChunksPerDocument() { return maxChunksPerDocument; }
}
