package com.aiengineering.chat_memory.domain.rule;

import com.aiengineering.chat_memory.domain.model.Role;
import com.aiengineering.chat_memory.domain.model.Turn;

import java.util.List;

/**
 * Decides WHEN old turns are folded into the summary, and how many. Pure Java.
 * <ul>
 *   <li><b>The picture</b>: {@code [ covered by the summary | sent word for word ]}. The right part grows by two with every turn.</li>
 *   <li><b>When</b>: once the right part is longer than {@code window + batch}, everything except the newest {@code window} messages is
 *       folded in. So the word-for-word part swings between {@code window} and {@code window + batch}.</li>
 *   <li><b>Why a batch</b>: without it every turn past the window would need its own summarising call, doubling the calls of a long chat.
 *       With a batch of 4 at most every second turn makes one. The summary is also rewritten less often, and each rewrite can lose detail.</li>
 *   <li><b>Same rule as the window</b>: the word-for-word part never starts with an assistant message; that message is folded in too.</li>
 * </ul>
 */
public final class SummaryPlan {
    private SummaryPlan() {}

    /**
     * @param covered how many messages the current summary already stands for
     * @return the new number of covered messages; equal to {@code covered} when no summarising is needed now
     */
    public static int coverUpTo(List<Turn> history, int covered, int window, int batch) {
        if (window < 0 || batch < 0) throw new IllegalArgumentException("Window and batch must not be negative.");
        int size = history.size();
        int from = Math.min(Math.max(covered, 0), size);
        if (size - from <= window + batch) return from;
        int target = size - window;
        while (target < size && history.get(target).role() == Role.ASSISTANT) target++;
        return Math.max(target, from);
    }
}
