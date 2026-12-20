package com.aiengineering.chat_memory.application;

import com.aiengineering.chat_memory.domain.model.ConversationInfo;
import com.aiengineering.chat_memory.domain.model.ConversationKey;
import com.aiengineering.chat_memory.domain.model.Deleted;
import com.aiengineering.chat_memory.domain.model.History;
import com.aiengineering.chat_memory.domain.model.MemorySettings;
import com.aiengineering.chat_memory.domain.model.Outgoing;
import com.aiengineering.chat_memory.domain.model.Reply;
import com.aiengineering.chat_memory.domain.model.Selection;
import com.aiengineering.chat_memory.domain.model.SendResult;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.port.Assistant;
import com.aiengineering.chat_memory.domain.port.ConversationStore;
import com.aiengineering.chat_memory.domain.port.HistoryTrimmer;
import com.aiengineering.chat_memory.domain.rule.Inputs;
import com.aiengineering.chat_memory.domain.rule.TokenEstimate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * One chat turn, start to finish. This class IS the lesson of the module: the model has no memory, so "memory" is these four steps.
 * <ol>
 *   <li><b>Load</b>: read the stored turns of this conversation ({@link ConversationStore#history}).</li>
 *   <li><b>Trim</b>: choose which of them to send again ({@link HistoryTrimmer#select}).</li>
 *   <li><b>Call</b>: send the system prompt, the kept turns and the new message ({@link Assistant#reply}).</li>
 *   <li><b>Save</b>: store the new message and the answer together ({@link ConversationStore#append}).</li>
 * </ol>
 * <ul>
 *   <li><b>Why save after the call, not before</b>: when the model call fails, nothing has been written, so the history never holds a question
 *       without an answer. The price: two requests to the same conversation at the same moment do not see each other's turn.</li>
 *   <li><b>Why trimming does not delete</b>: the store keeps everything; the window only limits what is SENT. You can widen it later and the
 *       old turns are still there. (Spring AI's {@code MessageWindowChatMemory} makes the other choice and evicts on save.)</li>
 *   <li><b>{@code memory: false}</b>: steps 1, 2 and 4 are skipped. Same model, same question, no history: the stateless call to compare with.</li>
 * </ul>
 */
@Service
public class ChatService {
    private final ConversationStore store;
    private final HistoryTrimmer trimmer;
    private final Assistant assistant;
    private final int defaultWindow;
    private final String system;
    /** Asked once: the store does not change while the app runs, and asking per request would add a step to every journal entry. */
    private final String storeKind;

    public ChatService(ConversationStore store, HistoryTrimmer trimmer, Assistant assistant,
                       @Value("${app.memory.window:20}") int defaultWindow,
                       @Value("${app.memory.system:You are a helpful assistant. Answer in one or two short sentences.}") String system) {
        this.store = store;
        this.trimmer = trimmer;
        this.assistant = assistant;
        this.defaultWindow = Inputs.window(defaultWindow, defaultWindow);
        this.system = system;
        this.storeKind = store.kind();
    }

    /** Costs one model call. */
    public SendResult send(String user, String conversationId, String message, boolean memory, Integer window) {
        ConversationKey key = ConversationKey.of(user, conversationId);
        Outgoing out = outgoing(key, Inputs.message(message), memory, Inputs.window(window, defaultWindow));
        Reply reply = assistant.reply(out.system(), out.messages());
        if (reply.text() == null || reply.text().isBlank()) {
            // An empty assistant message would be rejected by the provider on every later call of this conversation.
            throw new IllegalStateException("The model returned no text (stop reason: " + reply.finishReason() + "). Nothing was saved.");
        }
        int stored = out.storedMessages();
        if (memory) {
            store.append(key, List.of(Turn.user(message), Turn.assistant(reply.text())));
            stored += 2;
        }
        return new SendResult(key.id(), key.user(), reply.text(), memory, out.historySent(), out.historyDropped(), stored, out.window(),
                out.estimatedTokens(), reply.usage(), reply.finishReason(), storeKind);
    }

    /** Free: builds what {@link #send} would send, and stops before the model call. */
    public Outgoing preview(String user, String conversationId, String message, boolean memory, Integer window) {
        return outgoing(ConversationKey.of(user, conversationId), Inputs.message(message), memory, Inputs.window(window, defaultWindow));
    }

    private Outgoing outgoing(ConversationKey key, String message, boolean memory, int window) {
        List<Turn> history = memory ? store.history(key) : List.of();
        Selection kept = memory ? trimmer.select(history, window) : new Selection(List.of(), 0);
        List<Turn> messages = new ArrayList<>(kept.kept());
        messages.add(Turn.user(message));
        return new Outgoing(key.id(), key.user(), memory, system, messages, history.size(), kept.kept().size(), kept.dropped(), window,
                TokenEstimate.of(system, messages));
    }

    /** Free. An id nobody has written to is an empty history, not an error. */
    public History history(String user, String conversationId) {
        ConversationKey key = ConversationKey.of(user, conversationId);
        List<Turn> turns = store.history(key);
        return new History(key.id(), key.user(), turns, turns.size(), TokenEstimate.of(turns), storeKind);
    }

    /** Free. Forgetting is part of memory: a user can ask for it, and a privacy rule can require it. */
    public Deleted delete(String user, String conversationId) {
        ConversationKey key = ConversationKey.of(user, conversationId);
        return new Deleted(key.id(), key.user(), store.delete(key));
    }

    /** Free. Only the caller's own conversations. */
    public List<ConversationInfo> conversations(String user) {
        return store.conversations(ConversationKey.of(user, "any").user());
    }

    public MemorySettings settings() {
        return new MemorySettings(storeKind, defaultWindow, Inputs.WINDOW_MAX, Inputs.MESSAGE_MAX, system);
    }
}
