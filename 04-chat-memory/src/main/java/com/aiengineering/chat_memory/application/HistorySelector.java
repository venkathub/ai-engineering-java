package com.aiengineering.chat_memory.application;

import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Recall;
import com.aiengineering.chat_memory.domain.model.Selection;
import com.aiengineering.chat_memory.domain.model.Reply;
import com.aiengineering.chat_memory.domain.model.Summary;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.model.TurnOptions;
import com.aiengineering.chat_memory.domain.model.Usage;
import com.aiengineering.chat_memory.domain.port.ConversationStore;
import com.aiengineering.chat_memory.domain.port.ManagedMemory;
import com.aiengineering.chat_memory.domain.port.SummaryStore;
import com.aiengineering.chat_memory.domain.rule.SummaryPlan;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Step 1 and 2 of a turn: load the history and decide what of it is sent, by the strategy the request chose.
 * <ul>
 *   <li>{@code window}, {@code tokens}: read everything, then let a trimmer pick the tail to send. Nothing is changed.</li>
 *   <li>{@code summary}: old turns are represented by a stored summary. When enough new turns have piled up ({@link SummaryPlan}) and
 *       {@code mayCallModel} is true, the {@link Summariser} is called and the new summary is saved, before the chat call.</li>
 *   <li>{@code springai}: Spring AI's memory is asked; it returns what it kept.</li>
 * </ul>
 * {@code mayCallModel} is false for the free endpoints (preview, compare): they report {@code summaryDue} instead of spending tokens.
 */
@Component
public class HistorySelector {
    private final ConversationStore store;
    private final SummaryStore summaries;
    private final ManagedMemory springAi;
    private final SlidingWindowTrimmer window;
    private final TokenBudgetTrimmer tokens;
    private final Summariser summariser;
    private final MemoryDefaults defaults;

    public HistorySelector(ConversationStore store, SummaryStore summaries, ManagedMemory springAi, SlidingWindowTrimmer window,
                           TokenBudgetTrimmer tokens, Summariser summariser, MemoryDefaults defaults) {
        this.store = store;
        this.summaries = summaries;
        this.springAi = springAi;
        this.window = window;
        this.tokens = tokens;
        this.summariser = summariser;
        this.defaults = defaults;
    }

    public Recall recall(ConversationKey key, TurnOptions options, boolean mayCallModel) {
        if (!options.memory()) return Recall.nothing();
        return switch (options.strategy()) {
            case WINDOW -> { List<Turn> h = store.history(key); yield Recall.of(window.select(h, options.window()), h.size()); }
            case TOKENS -> { List<Turn> h = store.history(key); yield Recall.of(tokens.select(h, options.budget()), h.size()); }
            case SUMMARY -> summarised(key, store.history(key), options.window(), mayCallModel);
            case SPRING_AI -> { Selection s = springAi.recall(key, options.window()); yield Recall.of(s, s.kept().size() + s.dropped()); }
        };
    }

    private Recall summarised(ConversationKey key, List<Turn> history, int windowSize, boolean mayCallModel) {
        Summary current = summaries.find(key);
        // A summary that covers more than is stored belongs to a history that has since been replaced: ignore it.
        if (!current.present() || current.coveredMessages() > history.size()) current = Summary.NONE;
        int covered = current.coveredMessages();
        int target = SummaryPlan.coverUpTo(history, covered, windowSize, defaults.summaryBatch());
        Usage spent = Usage.NONE;
        boolean due = target > covered;
        if (due && mayCallModel) {
            Reply written = summariser.summarise(current.text(), history.subList(covered, target));
            current = new Summary(written.text().strip(), target);
            summaries.save(key, current);
            covered = target;
            spent = written.usage();
            due = false;
        }
        return new Recall(history.subList(covered, history.size()), history.size(), covered, current.text(), covered, spent, due);
    }
}
