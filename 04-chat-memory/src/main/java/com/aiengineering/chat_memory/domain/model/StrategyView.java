package com.aiengineering.chat_memory.domain.model;

/**
 * One row of the strategy comparison: what this strategy would send for the same message, and what that costs (an estimate).
 * {@code strategy} is a {@link Strategy} name, or {@code all} for "no trimming at all".
 */
public record StrategyView(String strategy, int historySent, int historyDropped, int estimatedTokens, boolean usesSummary, boolean summaryDue, String note) {}
