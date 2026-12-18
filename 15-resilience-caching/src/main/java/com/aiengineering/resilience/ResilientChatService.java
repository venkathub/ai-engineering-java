package com.aiengineering.resilience;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;

/**
 * Chat call hardened against failure.
 *
 * <ul>
 *   <li><b>What</b>: retry with backoff + concurrency limit around the LLM call.</li>
 *   <li><b>Why</b>: one slow provider must not exhaust your threads or fail users on a transient blip.</li>
 *   <li><b>When</b>: every production LLM call.</li>
 *   <li><b>Where</b>: service layer; enabled by {@code @EnableResilientMethods} on {@link ResilienceApplication} (verified in Spring Framework 7.1).</li>
 *   <li><b>Who</b>: SRE defines SLOs; engineers choose limits.</li>
 *   <li><b>Which</b>: retry only transient errors, never validation errors (learner: narrow {@code includes} to your exception types).</li>
 *   <li><b>How</b>: Spring's built-in {@code @Retryable} and {@code @ConcurrencyLimit}.</li>
 * </ul>
 */
@Service
public class ResilientChatService {
    private static final Logger log = LoggerFactory.getLogger(ResilientChatService.class);


    private final ChatClient chatClient;

    public ResilientChatService(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    @Retryable(maxRetries = 2, delay = 500, multiplier = 2.0) // exponential backoff; defaults retry any RuntimeException
    @ConcurrencyLimit(5)                                      // bulkhead: at most 5 simultaneous LLM calls
    public String ask(String question) {
        log.debug("LLM call attempt (a retry shows this line again; bulkhead allows 5 concurrent calls)");
        return chatClient.prompt().user(question).call().content();
    }
}
