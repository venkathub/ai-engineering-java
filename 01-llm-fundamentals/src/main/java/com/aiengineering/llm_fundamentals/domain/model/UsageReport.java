package com.aiengineering.llm_fundamentals.domain.model;

/** An answer plus the token counts you are billed for. */
public record UsageReport(String answer, Long promptTokens, Long completionTokens, Long totalTokens) {}
