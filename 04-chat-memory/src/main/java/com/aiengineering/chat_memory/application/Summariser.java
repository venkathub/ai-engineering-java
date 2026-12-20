package com.aiengineering.chat_memory.application;

import com.aiengineering.chat_memory.domain.model.Reply;
import com.aiengineering.chat_memory.domain.model.Turn;
import com.aiengineering.chat_memory.domain.port.Assistant;
import com.aiengineering.chat_memory.domain.rule.SummaryPrompt;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Asks the model to fold old turns into the running summary. <b>This is a second, separate model call</b>: it has its own system prompt and
 * one user message holding the previous summary and the turns to add. In the API journal it appears as a model call BEFORE the chat call
 * of the same request, and its tokens are reported apart ({@code summaryUsage}).
 */
@Component
public class Summariser {
    private final Assistant assistant;

    public Summariser(Assistant assistant) {
        this.assistant = assistant;
    }

    public Reply summarise(String previousSummary, List<Turn> turns) {
        Reply reply = assistant.reply(SummaryPrompt.SYSTEM, List.of(Turn.user(SummaryPrompt.request(previousSummary, turns))));
        if (reply.text() == null || reply.text().isBlank()) {
            throw new IllegalStateException("The model returned no summary (stop reason: " + reply.finishReason() + "). Nothing was saved.");
        }
        return reply;
    }
}
