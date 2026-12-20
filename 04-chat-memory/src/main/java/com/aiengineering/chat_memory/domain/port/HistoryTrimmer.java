package com.aiengineering.chat_memory.domain.port;

import com.aiengineering.chat_memory.domain.model.Selection;
import com.aiengineering.chat_memory.domain.model.Turn;

import java.util.List;

/**
 * <b>Port</b>: decides which stored turns are sent again.
 * <b>Why</b> it exists: every resent turn costs input tokens on every call, and a long enough history no longer fits the context window.
 * <b>Which</b>: the sliding window (the last N messages) today; a token budget and a summary of old turns are other answers to the same question.
 */
public interface HistoryTrimmer {
    /** @param limit the most messages to keep (0 keeps none) */
    Selection select(List<Turn> history, int limit);
}
