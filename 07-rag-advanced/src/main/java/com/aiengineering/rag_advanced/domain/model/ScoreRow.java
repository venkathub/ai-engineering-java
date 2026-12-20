package com.aiengineering.rag_advanced.domain.model;

/**
 * How one technique did over all scoreboard questions.
 *
 * @param hitAt1         in how many questions the right chunk was first
 * @param hitAt3         in how many it was among the first three
 * @param meanReciprocal the mean of 1/rank (0 when not found): 1.0 means always first
 */
public record ScoreRow(String technique, int questions, int hitAt1, int hitAt3, double meanReciprocal, int chatCalls) {}
