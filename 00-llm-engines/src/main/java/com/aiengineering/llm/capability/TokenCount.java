package com.aiengineering.llm.capability;

/** Free token count of a text (no answer generated). */
public record TokenCount(long inputTokens, int characters) {}
