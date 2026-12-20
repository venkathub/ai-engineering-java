package com.aiengineering.chat_memory.application;

import com.aiengineering.chat_memory.domain.model.Selection;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.port.HistoryTrimmer;
import com.aiengineering.chat_memory.domain.rule.TokenBudget;
import org.springframework.stereotype.Component;

import java.util.List;

/** Trimming by cost: keep the recent messages that fit a token budget ({@link TokenBudget} holds the rule). A bean so it is a step in the API journal. */
@Component
public class TokenBudgetTrimmer implements HistoryTrimmer {
    @Override
    public Selection select(List<Turn> history, int limit) {
        return TokenBudget.keep(history, limit);
    }
}
