package com.aiengineering.rag_basics.domain.model;

/**
 * One retrieved chunk. {@code number} is its place in the prompt and the number the answer cites, like [1]; it is 0 for a chunk that was
 * found but not used because its score is below the threshold. Showing those near misses is how you tune the threshold.
 */
public record Hit(int number, String source, int index, double score, boolean used, String text) {}
