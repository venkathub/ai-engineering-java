package com.aiengineering.embeddings.domain.model;

/**
 * One text of a ranking. {@code rank} is its place by meaning, {@code keywordRank} its place if only shared words counted. Texts with the same
 * keyword overlap (often all zero) keep the order they were sent in, so a keyword place among such texts is a tie, not a finding.
 */
public record Ranked(String text, double cosine, double dot, double euclidean, double keywordOverlap, int rank, int keywordRank) {}
