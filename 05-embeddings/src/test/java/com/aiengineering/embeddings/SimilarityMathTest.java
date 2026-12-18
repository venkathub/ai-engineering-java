package com.aiengineering.embeddings;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SimilarityMathTest {
    @Test void identicalVectorsScoreOne() { assertEquals(1.0, SimilarityMath.cosine(new float[]{1, 2}, new float[]{1, 2}), 1e-9); }
    @Test void orthogonalVectorsScoreZero() { assertEquals(0.0, SimilarityMath.cosine(new float[]{1, 0}, new float[]{0, 1}), 1e-9); }
    @Test void zeroVectorScoresZero() { assertEquals(0.0, SimilarityMath.cosine(new float[]{0, 0}, new float[]{1, 1}), 1e-9); }
    @Test void dimensionMismatchRejected() { assertThrows(IllegalArgumentException.class, () -> SimilarityMath.cosine(new float[]{1}, new float[]{1, 2})); }
}
