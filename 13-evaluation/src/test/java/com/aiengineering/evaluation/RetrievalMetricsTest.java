package com.aiengineering.evaluation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RetrievalMetricsTest {
    @Test void hitRateCountsOnlyTopK() {
        var retrieved = List.of(List.of("a", "b", "c"), List.of("x", "y", "z"));
        var expected = List.of("b", "z");
        assertEquals(0.5, RetrievalMetrics.hitRateAtK(retrieved, expected, 2), 1e-9); // z is rank 3
        assertEquals(1.0, RetrievalMetrics.hitRateAtK(retrieved, expected, 3), 1e-9);
    }
}
