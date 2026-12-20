package com.aiengineering.rag_basics.application;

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
    private final int topK;
    private final double threshold;
    private final int maxDocuments;
    private final int maxChunksPerDocument;
    private final int maxAnswerTokens;

    public RagDefaults(@Value("${app.rag.chunk-size}") int chunkSize, @Value("${app.rag.overlap}") int overlap, @Value("${app.rag.top-k}") int topK,
                       @Value("${app.rag.threshold}") double threshold, @Value("${app.rag.max-documents}") int maxDocuments,
                       @Value("${app.rag.max-chunks-per-document}") int maxChunksPerDocument, @Value("${app.rag.max-answer-tokens}") int maxAnswerTokens) {
        if (chunkSize < 100 || chunkSize > 2000) throw new IllegalStateException("app.rag.chunk-size must be 100 to 2000, not " + chunkSize + ".");
        if (overlap < 0 || overlap > chunkSize / 2) throw new IllegalStateException("app.rag.overlap must be 0 to half of app.rag.chunk-size, not " + overlap + ".");
        if (topK < 1 || topK > 10) throw new IllegalStateException("app.rag.top-k must be 1 to 10, not " + topK + ".");
        if (Double.isNaN(threshold) || threshold < 0 || threshold > 1) throw new IllegalStateException("app.rag.threshold must be 0 to 1, not " + threshold + ".");
        if (maxDocuments < 1) throw new IllegalStateException("app.rag.max-documents must be at least 1, not " + maxDocuments + ".");
        if (maxChunksPerDocument < 1) throw new IllegalStateException("app.rag.max-chunks-per-document must be at least 1, not " + maxChunksPerDocument + ".");
        if (maxAnswerTokens < 50) throw new IllegalStateException("app.rag.max-answer-tokens must be at least 50, not " + maxAnswerTokens + ".");
        this.chunkSize = chunkSize;
        this.overlap = overlap;
        this.topK = topK;
        this.threshold = threshold;
        this.maxDocuments = maxDocuments;
        this.maxChunksPerDocument = maxChunksPerDocument;
        this.maxAnswerTokens = maxAnswerTokens;
    }

    public int chunkSize() { return chunkSize; }
    public int overlap() { return overlap; }
    public int topK() { return topK; }
    public double threshold() { return threshold; }
    public int maxDocuments() { return maxDocuments; }
    public int maxChunksPerDocument() { return maxChunksPerDocument; }
    public int maxAnswerTokens() { return maxAnswerTokens; }
}
