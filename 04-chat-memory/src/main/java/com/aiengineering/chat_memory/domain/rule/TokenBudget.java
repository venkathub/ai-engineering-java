package com.aiengineering.chat_memory.domain.rule;

import com.aiengineering.chat_memory.domain.model.Role;
import com.aiengineering.chat_memory.domain.model.Selection;
import com.aiengineering.chat_memory.domain.model.Turn;

import java.util.List;

/**
 * Trimming by cost instead of by count: keep the most recent messages whose estimated tokens fit a budget. Pure Java.
 * <ul>
 *   <li><b>How</b>: walk from the newest message backwards, adding each one's estimate, and stop before the budget would be exceeded.</li>
 *   <li><b>Why not skip one big message and keep going</b>: a history with a hole in it reads as a different conversation. The kept part is
 *       always the unbroken tail, so one very long message can push out everything before it.</li>
 *   <li><b>Same rule as the window</b>: the kept part never starts with an assistant message.</li>
 *   <li><b>The budget is for the history only</b>: the system prompt and the new message are on top of it.</li>
 * </ul>
 */
public final class TokenBudget {
    private TokenBudget() {}

    public static Selection keep(List<Turn> history, int maxTokens) {
        if (maxTokens < 0) throw new IllegalArgumentException("Budget must not be negative.");
        int from = history.size();
        int used = 0;
        while (from > 0 && used + TokenEstimate.of(history.get(from - 1)) <= maxTokens) {
            from--;
            used += TokenEstimate.of(history.get(from));
        }
        while (from < history.size() && history.get(from).role() == Role.ASSISTANT) from++;
        return new Selection(history.subList(from, history.size()), from);
    }
}
