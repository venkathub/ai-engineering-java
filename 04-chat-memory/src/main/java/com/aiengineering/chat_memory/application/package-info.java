/**
 * <b>Application</b>: the use cases. {@code ChatService} runs one turn (load, trim, call, save); {@code HistorySelector} picks what is sent by
 * strategy, using {@code SlidingWindowTrimmer}, {@code TokenBudgetTrimmer} or the {@code Summariser}.
 * Depends on the domain ports only: no Spring AI, no HTTP types, no SQL.
 */
package com.aiengineering.chat_memory.application;
