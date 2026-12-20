package com.aiengineering.chat_memory.application;

import com.aiengineering.chat_memory.domain.rule.Inputs;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The {@code app.memory.*} settings, checked once at start-up: a value outside the limits stops the application instead of failing a request later.
 * Final on purpose: it only holds values, so it should not show up as a step in the API journal (the journal cannot wrap a final class).
 */
@Component
public final class MemoryDefaults {
    private final int window;
    private final int budget;
    private final int summaryBatch;
    private final String system;

    public MemoryDefaults(@Value("${app.memory.window:20}") int window,
                          @Value("${app.memory.token-budget:400}") int budget,
                          @Value("${app.memory.summary-batch:4}") int summaryBatch,
                          @Value("${app.memory.system:You are a helpful assistant. Answer in one or two short sentences.}") String system) {
        this.window = Inputs.window(window, window);
        this.budget = Inputs.budget(budget, budget);
        if (summaryBatch < 0 || summaryBatch > Inputs.WINDOW_MAX) throw new IllegalArgumentException("Summary batch must be 0 to " + Inputs.WINDOW_MAX + " messages.");
        if (system == null || system.isBlank()) throw new IllegalArgumentException("The system prompt must not be empty.");
        this.summaryBatch = summaryBatch;
        this.system = system;
    }

    public int window() { return window; }
    public int budget() { return budget; }
    public int summaryBatch() { return summaryBatch; }
    public String system() { return system; }
}
