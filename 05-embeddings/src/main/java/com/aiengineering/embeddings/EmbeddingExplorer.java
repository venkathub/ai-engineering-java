package com.aiengineering.embeddings;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

/**
 * Hands-on playground for embeddings.
 *
 * <ul>
 *   <li><b>What</b>: embeds sentences and ranks them by similarity to a query.</li>
 *   <li><b>Why</b>: see with your own eyes that meaning, not keywords, drives the ranking.</li>
 *   <li><b>When</b>: before building RAG (module 06).</li>
 *   <li><b>Where</b>: service layer; EmbeddingModel is auto-configured.</li>
 *   <li><b>Who</b>: you; later the indexing pipeline reuses the same idea.</li>
 *   <li><b>Which</b>: batch inputs (embedModel.embed(List)) to cut latency/cost.</li>
 *   <li><b>How</b>: embed corpus once, embed query, sort by {@link SimilarityMath#cosine}.</li>
 * </ul>
 */
@Service
public class EmbeddingExplorer {
    private static final Logger log = LoggerFactory.getLogger(EmbeddingExplorer.class);


    private final EmbeddingModel embeddingModel;

    public EmbeddingExplorer(EmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    public record Scored(String text, double score) {}

    /** Ranks the corpus by cosine similarity to the query and returns scores, so you can SEE the geometry. */
    public java.util.List<Scored> rank(String query, java.util.List<String> corpus) {
        log.debug("rank: embedding 1 query + {} corpus sentence(s) (2 provider calls: one single, one batched)", corpus.size());
        float[] q = embeddingModel.embed(query);
        java.util.List<float[]> vectors = embeddingModel.embed(corpus);
        log.debug("rank: vectors have {} dimensions; scoring with cosine similarity", q.length);
        return java.util.stream.IntStream.range(0, corpus.size())
                .mapToObj(i -> new Scored(corpus.get(i), SimilarityMath.cosine(q, vectors.get(i))))
                .sorted(java.util.Comparator.comparingDouble(Scored::score).reversed())
                .toList();
    }

    public java.util.List<String> topK(String query, java.util.List<String> corpus, int k) {
        float[] q = embeddingModel.embed(query);
        java.util.List<float[]> vectors = embeddingModel.embed(corpus); // one batched call = cheaper/faster
        return java.util.stream.IntStream.range(0, corpus.size()).boxed()
                .sorted(java.util.Comparator.comparingDouble((Integer i) -> -SimilarityMath.cosine(q, vectors.get(i))))
                .limit(k).map(corpus::get).toList();
    }
}
