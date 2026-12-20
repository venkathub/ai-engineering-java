package com.aiengineering.chat_memory.support;

import com.aiengineering.chat_memory.application.ChatService;
import com.aiengineering.chat_memory.application.HistorySelector;
import com.aiengineering.chat_memory.application.MemoryDefaults;
import com.aiengineering.chat_memory.application.SlidingWindowTrimmer;
import com.aiengineering.chat_memory.application.Summariser;
import com.aiengineering.chat_memory.application.TokenBudgetTrimmer;
import com.aiengineering.chat_memory.domain.port.Assistant;
import com.aiengineering.chat_memory.domain.port.ConversationStore;
import com.aiengineering.chat_memory.domain.port.SummaryStore;
import com.aiengineering.chat_memory.infrastructure.springai.SpringAiWindowMemory;

/** Builds the real object graph of the module by hand, the way Spring does at start-up, with the store and the model supplied by the test. */
public final class Wiring {
    public static final String SYSTEM = "Be brief.";
    public static final int BUDGET = 400;
    public static final int BATCH = 4;

    private Wiring() {}

    public static ChatService chat(ConversationStore store, SummaryStore summaries, Assistant model, int window) {
        return chat(store, summaries, model, window, BUDGET, BATCH);
    }

    public static ChatService chat(ConversationStore store, SummaryStore summaries, Assistant model, int window, int budget, int batch) {
        var defaults = new MemoryDefaults(window, budget, batch, SYSTEM);
        var springAi = new SpringAiWindowMemory(store);
        var selector = new HistorySelector(store, summaries, springAi, new SlidingWindowTrimmer(), new TokenBudgetTrimmer(), new Summariser(model), defaults);
        return new ChatService(store, summaries, selector, model, springAi, defaults);
    }
}
