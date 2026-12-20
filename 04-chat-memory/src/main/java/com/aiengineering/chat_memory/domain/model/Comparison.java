package com.aiengineering.chat_memory.domain.model;

import java.util.List;

/** The same conversation and message under every strategy, side by side. Built without calling the model. */
public record Comparison(String conversationId, String user, int storedMessages, int window, int budget, List<StrategyView> strategies) {
    public Comparison {
        strategies = List.copyOf(strategies);
    }
}
