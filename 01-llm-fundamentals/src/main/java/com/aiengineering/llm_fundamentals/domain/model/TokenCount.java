package com.aiengineering.llm_fundamentals.domain.model;

/** Free token count of a text (no answer generated). */
public record TokenCount(long inputTokens, int characters) {}
