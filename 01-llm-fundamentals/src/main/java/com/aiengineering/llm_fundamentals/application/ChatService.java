package com.aiengineering.llm_fundamentals.application;

import com.aiengineering.llm_fundamentals.domain.model.ChatRequest;
import com.aiengineering.llm_fundamentals.domain.model.StreamChunk;
import com.aiengineering.llm_fundamentals.domain.port.LlmChat;
import com.aiengineering.llm_fundamentals.domain.rule.Inputs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * The two ways to chat: wait for the whole answer, or stream it.
 *
 * <ul>
 *   <li><b>What</b>: one user question with the module's system prompt, answered blocking ({@link #ask}) or progressively ({@link #stream}).</li>
 *   <li><b>Why</b>: the smallest useful LLM use case. Both methods send the SAME request (same system prompt) and differ only in delivery.</li>
 *   <li><b>When</b>: any one-shot Q&amp;A; use streaming for user-facing UIs, blocking for batch jobs.</li>
 *   <li><b>Who</b>: called by {@code ChatController}; talks to the provider only through the {@link LlmChat} port.</li>
 *   <li><b>Which</b>: the concrete model is configuration (application.yml) behind the port: loose coupling.</li>
 * </ul>
 */
@Service
public class ChatService {
    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    /** System role = behaviour rules, sent with every chat request. */
    public static final String SYSTEM_PROMPT = "You are a concise assistant for Java developers.";

    private final LlmChat llm;

    public ChatService(LlmChat llm) {
        this.llm = llm;
    }

    public String ask(String question) {
        Inputs.question(question, Inputs.QUESTION_CHAT);
        log.debug("chat: question has {} chars; sending system prompt + user message", question.length());
        return llm.complete(ChatRequest.ofUser(SYSTEM_PROMPT, question)).answer();
    }

    public Flux<StreamChunk> stream(String question) {
        Inputs.question(question, Inputs.QUESTION_CHAT);
        log.debug("chat: streaming; pieces are forwarded as the provider produces them");
        return llm.stream(SYSTEM_PROMPT, question);
    }
}
