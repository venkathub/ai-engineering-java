package com.aiengineering.chat_memory.domain.rule;

import com.aiengineering.chat_memory.domain.model.Role;
import com.aiengineering.chat_memory.domain.model.Selection;
import com.aiengineering.chat_memory.domain.model.Turn;

import java.util.List;

/**
 * The simplest trimming rule: keep the most recent messages. Pure Java.
 * <ul>
 *   <li><b>What</b>: the last {@code limit} messages of the history.</li>
 *   <li><b>The one subtle rule</b>: a window must not START with an assistant message. Cutting between a question and its answer would send
 *       an answer to a question the model cannot see, and the provider APIs expect the list to open with a user message. So when the cut lands
 *       on an assistant message, that message is dropped too. With {@code limit} 3 a window can therefore hold 2 messages.</li>
 *   <li><b>What it costs</b>: anything older than the window is forgotten, however important. "My name is Asha" from turn 1 is gone at turn 12.</li>
 * </ul>
 */
public final class SlidingWindow {
    private SlidingWindow() {}

    public static Selection keep(List<Turn> history, int limit) {
        if (limit < 0) throw new IllegalArgumentException("Window must not be negative.");
        int from = Math.max(0, history.size() - limit);
        while (from < history.size() && history.get(from).role() == Role.ASSISTANT) from++;
        return new Selection(history.subList(from, history.size()), from);
    }
}
