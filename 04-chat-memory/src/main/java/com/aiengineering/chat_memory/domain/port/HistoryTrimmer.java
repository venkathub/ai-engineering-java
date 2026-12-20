package com.aiengineering.chat_memory.domain.port;

import com.aiengineering.chat_memory.domain.model.Selection;
import com.aiengineering.chat_memory.domain.model.Turn;

import java.util.List;

/**
 * <b>Port</b>: decides which stored turns are sent again.
 * <b>Why</b> it exists: every resent turn costs input tokens on every call, and a long enough history no longer fits the context window.
 * <b>Which</b>: {@code SlidingWindowTrimmer} (the last N messages) and {@code TokenBudgetTrimmer} (what fits a token budget). Summarising is a
 * different kind of answer (it needs a model call and a place to keep the summary), so it lives in {@code HistorySelector}.
 */
public interface HistoryTrimmer {
    /** @param limit the most to keep, in the unit of the strategy: messages for a window, estimated tokens for a budget (0 keeps none) */
    Selection select(List<Turn> history, int limit);
}
