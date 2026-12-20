package com.aiengineering.chat_memory.support;

import com.aiengineering.chat_memory.domain.model.Reply;
import com.aiengineering.chat_memory.domain.model.ReplyChunk;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.model.Usage;
import com.aiengineering.chat_memory.domain.port.Assistant;
import com.aiengineering.chat_memory.domain.rule.SummaryPrompt;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;

/**
 * A model for tests. Chat calls are recorded in {@link #received} and answered "answer N"; summarising calls (recognised by their system
 * prompt) are recorded in {@link #summaryRequests} and answered "summary N". Input tokens are 10 per message sent, so a test can see cost follow history.
 */
public class ScriptedAssistant implements Assistant {
    public final List<List<Turn>> received = new ArrayList<>();
    public final List<String> systems = new ArrayList<>();
    public final List<String> summaryRequests = new ArrayList<>();
    public RuntimeException failure;
    public RuntimeException summaryFailure;
    public String fixedAnswer;
    /** When set, a stream sends these pieces and then fails instead of finishing. */
    public RuntimeException streamFailureAfterPieces;

    @Override
    public Reply reply(String system, List<Turn> messages) {
        if (SummaryPrompt.SYSTEM.equals(system)) {
            if (summaryFailure != null) throw summaryFailure;
            summaryRequests.add(messages.get(0).text());
            return new Reply("summary " + summaryRequests.size(), new Usage(200, 40), "end_turn");
        }
        if (failure != null) throw failure;
        systems.add(system);
        received.add(List.copyOf(messages));
        String text = fixedAnswer != null ? fixedAnswer : "answer " + received.size();
        return new Reply(text, new Usage(10L * messages.size(), 5), "end_turn");
    }

    /** The blocking answer cut into two pieces, then Done. */
    @Override
    public Flux<ReplyChunk> stream(String system, List<Turn> messages) {
        return Flux.defer(() -> {
            if (streamFailureAfterPieces != null) {
                return Flux.<ReplyChunk>just(new ReplyChunk.Text("half an ans")).concatWith(Flux.error(streamFailureAfterPieces));
            }
            Reply r = reply(system, messages);
            int mid = r.text().length() / 2;
            return Flux.just(new ReplyChunk.Text(r.text().substring(0, mid)), new ReplyChunk.Text(r.text().substring(mid)), new ReplyChunk.Done(r));
        });
    }

    public List<String> lastTexts() {
        return received.get(received.size() - 1).stream().map(Turn::text).toList();
    }

    public String lastSystem() {
        return systems.get(systems.size() - 1);
    }
}
