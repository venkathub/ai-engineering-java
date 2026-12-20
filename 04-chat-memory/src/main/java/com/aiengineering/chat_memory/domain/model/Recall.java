package com.aiengineering.chat_memory.domain.model;

import java.util.List;

/**
 * What was recalled for one turn: the stored turns to send word for word, and (summary strategy) the summary standing in for older ones.
 * <ul>
 *   <li>{@code stored}: messages in the store. {@code dropped}: how many of them are NOT sent word for word.</li>
 *   <li>{@code summary} / {@code summarisedMessages}: the summary text and how many messages it covers; null and 0 for other strategies.</li>
 *   <li>{@code summaryUsage}: tokens of the summarising call made for THIS turn ({@link Usage#NONE} when none was made).</li>
 *   <li>{@code summaryDue}: a preview only: sending now would first make a summarising call.</li>
 * </ul>
 */
public record Recall(List<Turn> kept, int stored, int dropped, String summary, int summarisedMessages, Usage summaryUsage, boolean summaryDue) {
    public Recall {
        kept = List.copyOf(kept);
    }

    public static Recall nothing() {
        return new Recall(List.of(), 0, 0, null, 0, Usage.NONE, false);
    }

    public static Recall of(Selection s, int stored) {
        return new Recall(s.kept(), stored, s.dropped(), null, 0, Usage.NONE, false);
    }
}
