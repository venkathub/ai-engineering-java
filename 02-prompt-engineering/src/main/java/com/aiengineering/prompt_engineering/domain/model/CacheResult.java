package com.aiengineering.prompt_engineering.domain.model;

/**
 * One call over a long, fixed system prompt, with or without prompt caching.
 * {@code usage.inputTokens} is the UNCACHED part of the prompt; {@code cacheReadTokens} were served from the cache, {@code cacheWriteTokens} were written to
 * it by this call. {@code promptTokens} is the whole prompt (the three added up). {@code requested} says whether caching was asked for.
 */
public record CacheResult(String answer, Usage usage, long cacheReadTokens, long cacheWriteTokens, long promptTokens, boolean requested, String note) {}
