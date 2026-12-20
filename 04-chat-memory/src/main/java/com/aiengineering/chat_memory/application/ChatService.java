package com.aiengineering.chat_memory.application;

import com.aiengineering.chat_memory.domain.model.Comparison;
import com.aiengineering.chat_memory.domain.model.ConversationInfo;
import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Deleted;
import com.aiengineering.chat_memory.domain.model.History;
import com.aiengineering.chat_memory.domain.model.MemorySettings;
import com.aiengineering.chat_memory.domain.model.Outgoing;
import com.aiengineering.chat_memory.domain.model.Recall;
import com.aiengineering.chat_memory.domain.model.Reply;
import com.aiengineering.chat_memory.domain.model.ReplyChunk;
import com.aiengineering.chat_memory.domain.model.SendResult;
import com.aiengineering.chat_memory.domain.model.Strategy;
import com.aiengineering.chat_memory.domain.model.StrategyView;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.model.TurnEvent;
import com.aiengineering.chat_memory.domain.model.TurnOptions;
import com.aiengineering.chat_memory.domain.model.Usage;
import com.aiengineering.chat_memory.domain.port.Assistant;
import com.aiengineering.chat_memory.domain.port.ConversationStore;
import com.aiengineering.chat_memory.domain.port.ManagedMemory;
import com.aiengineering.chat_memory.domain.port.SummaryStore;
import com.aiengineering.chat_memory.domain.rule.Inputs;
import com.aiengineering.chat_memory.domain.rule.SummaryPrompt;
import com.aiengineering.chat_memory.domain.rule.TokenEstimate;
import com.aiengineering.labguards.Redact;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;

/**
 * One chat turn, start to finish. This class IS the lesson of the module: the model has no memory, so "memory" is these four steps.
 * <ol>
 *   <li><b>Load</b> and</li>
 *   <li><b>Trim</b>: read the stored turns and choose what is sent again ({@link HistorySelector#recall}, by the request's strategy).</li>
 *   <li><b>Call</b>: send the system prompt, the kept turns and the new message ({@link Assistant#reply} or {@link Assistant#stream}).</li>
 *   <li><b>Save</b>: store the new message and the answer together ({@link ConversationStore#append}).</li>
 * </ol>
 * <ul>
 *   <li><b>Why save after the call, not before</b>: when the model call fails, nothing has been written, so the history never holds a question
 *       without an answer. The price: two requests to the same conversation at the same moment do not see each other's turn.</li>
 *   <li><b>Why trimming does not delete</b>: the store keeps everything; a strategy only limits what is SENT. The exception is {@code springai},
 *       where Spring AI's memory evicts on save; that is the point of having it here to compare.</li>
 *   <li><b>{@code memory: false}</b>: steps 1, 2 and 4 are skipped. Same model, same question, no history: the stateless call to compare with.</li>
 *   <li><b>Streaming</b>: the same turn, with step 3 delivered piece by piece. Step 4 runs only when the stream has ENDED with a complete
 *       answer; a failure or a caller who hangs up saves nothing.</li>
 * </ul>
 */
@Service
public class ChatService {
    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ConversationStore store;
    private final SummaryStore summaries;
    private final HistorySelector selector;
    private final Assistant assistant;
    private final ManagedMemory springAi;
    private final MemoryDefaults defaults;
    /** Asked once: the store does not change while the app runs, and asking per request would add a step to every journal entry. */
    private final String storeKind;

    public ChatService(ConversationStore store, SummaryStore summaries, HistorySelector selector, Assistant assistant, ManagedMemory springAi,
                       MemoryDefaults defaults) {
        this.store = store;
        this.summaries = summaries;
        this.selector = selector;
        this.assistant = assistant;
        this.springAi = springAi;
        this.defaults = defaults;
        this.storeKind = store.kind();
    }

    // ------------------------------------------------------------------ the turn

    /** Costs one model call; one more when the summary strategy has to fold old turns into the summary first. */
    public SendResult send(String user, String conversationId, String message, Boolean memory, String strategy, Integer window, Integer budget) {
        ConversationKey key = ConversationKey.of(user, conversationId);
        String clean = Inputs.message(message);
        TurnOptions options = options(memory, strategy, window, budget);
        Recall recall = selector.recall(key, options, true);
        Outgoing out = outgoing(key, clean, options, recall);
        Reply reply = assistant.reply(out.system(), out.messages());
        return finish(key, clean, options, recall, out, reply);
    }

    /**
     * The same turn as server-sent pieces. Everything before the model call (validation, loading, trimming, a due summary) happens BEFORE the
     * Flux is returned, so a bad request is an ordinary 400 and not a broken stream.
     */
    public Flux<TurnEvent> stream(String user, String conversationId, String message, Boolean memory, String strategy, Integer window, Integer budget) {
        ConversationKey key = ConversationKey.of(user, conversationId);
        String clean = Inputs.message(message);
        TurnOptions options = options(memory, strategy, window, budget);
        Recall recall = selector.recall(key, options, true);
        Outgoing out = outgoing(key, clean, options, recall);
        return assistant.stream(out.system(), out.messages())
                .<TurnEvent>map(chunk -> switch (chunk) {
                    case ReplyChunk.Text t -> new TurnEvent.Delta(t.text());
                    case ReplyChunk.Done d -> new TurnEvent.Result(finish(key, clean, options, recall, out, d.reply()));
                })
                .onErrorResume(e -> {
                    // Three different endings, told apart by type. Only text written in this module reaches the caller, never the upstream text.
                    if (e instanceof EmptyAnswerException || e instanceof TurnNotSavedException) return Flux.just(new TurnEvent.Problem(e.getMessage()));
                    log.warn("streamed turn failed, turn not saved: {}: {}", e.getClass().getName(), Redact.message(e));   // a provider can echo a key
                    return Flux.just(new TurnEvent.Problem("The model call failed before the answer finished. The turn was not saved."));
                });
    }

    /** Step 4, shared by the blocking and the streamed turn. */
    private SendResult finish(ConversationKey key, String message, TurnOptions options, Recall recall, Outgoing out, Reply reply) {
        if (reply.text() == null || reply.text().isBlank()) {
            // An empty assistant message would be rejected by the provider on every later call of this conversation.
            throw new EmptyAnswerException("The model returned no text. The turn was not saved.");
        }
        int stored = recall.stored();
        if (options.memory()) {
            List<Turn> turn = List.of(Turn.user(message), Turn.assistant(reply.text()));
            try {
                if (options.strategy() == Strategy.SPRING_AI) {
                    // Summary first: Spring AI is about to evict the messages it stood for. If the delete came second and failed, a summary of
                    // deleted messages would stay behind. This order only ever costs a summary that can be written again.
                    summaries.delete(key);
                    stored = springAi.remember(key, options.window(), turn);
                } else {
                    store.append(key, turn);
                    stored += 2;
                }
            } catch (RuntimeException e) {
                log.warn("the model answered but the turn could not be saved (conversation {} of user {})", key.id(), key.user(), e);
                throw new TurnNotSavedException(e);
            }
        }
        return new SendResult(key.id(), key.user(), reply.text(), options.memory(), options.strategy().wire(), out.historySent(), out.historyDropped(),
                stored, options.window(), options.budget(), out.estimatedTokens(), reply.usage(), reply.finishReason(), storeKind,
                recall.summary(), recall.summarisedMessages(), recall.summaryUsage());
    }

    // ------------------------------------------------------------------ free: look before you spend

    /** Free: builds what {@link #send} would send, and stops before any model call. */
    public Outgoing preview(String user, String conversationId, String message, Boolean memory, String strategy, Integer window, Integer budget) {
        ConversationKey key = ConversationKey.of(user, conversationId);
        String clean = Inputs.message(message);
        TurnOptions options = options(memory, strategy, window, budget);
        return outgoing(key, clean, options, selector.recall(key, options, false));
    }

    /**
     * Free: the same conversation and message under every strategy, plus "all" (no trimming), with what each would cost. This is where
     * trimming pays off in numbers: on a long conversation "all" keeps growing while the others stay flat.
     */
    public Comparison compare(String user, String conversationId, String message, Integer window, Integer budget) {
        ConversationKey key = ConversationKey.of(user, conversationId);
        String clean = Inputs.message(message);
        int w = Inputs.window(window, defaults.window());
        int b = Inputs.budget(budget, defaults.budget());
        List<Turn> everything = new ArrayList<>(store.history(key));
        int stored = everything.size();
        everything.add(Turn.user(clean));
        List<StrategyView> rows = new ArrayList<>();
        rows.add(new StrategyView("all", stored, 0, TokenEstimate.of(defaults.system(), everything), false, false, "no trimming: grows with every turn"));
        for (Strategy s : new Strategy[]{Strategy.WINDOW, Strategy.TOKENS, Strategy.SUMMARY}) {
            Outgoing o = outgoing(key, clean, new TurnOptions(true, s, w, b), selector.recall(key, new TurnOptions(true, s, w, b), false));
            rows.add(new StrategyView(s.wire(), o.historySent(), o.historyDropped(), o.estimatedTokens(), o.summary() != null, o.summaryDue(), switch (s) {
                case WINDOW -> "the last " + w + " messages";
                case TOKENS -> "recent messages within " + b + " estimated tokens";
                default -> o.summaryDue() ? "the next send first makes a summarising call" : o.summary() != null
                        ? o.summarisedMessages() + " old messages stand as a summary in the system prompt" : "no summary yet: the history is still short";
            }));
        }
        return new Comparison(key.id(), key.user(), stored, w, b, rows);
    }

    private Outgoing outgoing(ConversationKey key, String message, TurnOptions options, Recall recall) {
        String system = SummaryPrompt.withSummary(defaults.system(), recall.summary());
        List<Turn> messages = new ArrayList<>(recall.kept());
        messages.add(Turn.user(message));
        return new Outgoing(key.id(), key.user(), options.memory(), options.strategy().wire(), system, messages, recall.stored(), recall.kept().size(),
                recall.dropped(), options.window(), options.budget(), TokenEstimate.of(system, messages),
                recall.summary(), recall.summarisedMessages(), recall.summaryDue());
    }

    private TurnOptions options(Boolean memory, String strategy, Integer window, Integer budget) {
        Strategy s = Strategy.parse(strategy);
        int w = Inputs.window(window, defaults.window());
        // Spring AI cuts at a user message, so a window of 1 would keep nothing at all: every turn would erase the whole conversation.
        if (s == Strategy.SPRING_AI && w < 2) throw new IllegalArgumentException("Window must be at least 2 for the springai strategy: Spring AI keeps whole question-and-answer pairs, so a smaller window would erase the conversation on every turn.");
        return new TurnOptions(!Boolean.FALSE.equals(memory), s, w, Inputs.budget(budget, defaults.budget()));
    }

    // ------------------------------------------------------------------ free: the store

    /** Free. An id nobody has written to is an empty history, not an error. */
    public History history(String user, String conversationId) {
        ConversationKey key = ConversationKey.of(user, conversationId);
        List<Turn> turns = store.history(key);
        return new History(key.id(), key.user(), turns, turns.size(), TokenEstimate.of(turns), storeKind);
    }

    /** Free. Forgetting is part of memory: a user can ask for it, and a privacy rule can require it. The summary goes too: it is their words, shortened. */
    public Deleted delete(String user, String conversationId) {
        ConversationKey key = ConversationKey.of(user, conversationId);
        summaries.delete(key);
        return new Deleted(key.id(), key.user(), store.delete(key));
    }

    /** Free. Only the caller's own conversations. */
    public List<ConversationInfo> conversations(String user) {
        return store.conversations(ConversationKey.of(user, "any").user());
    }

    public MemorySettings settings() {
        return new MemorySettings(storeKind, Strategy.names(), defaults.window(), Inputs.WINDOW_MAX, defaults.budget(), Inputs.BUDGET_MAX,
                defaults.summaryBatch(), Inputs.MESSAGE_MAX, defaults.system());
    }
}
