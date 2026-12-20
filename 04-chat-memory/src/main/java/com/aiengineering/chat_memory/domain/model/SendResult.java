package com.aiengineering.chat_memory.domain.model;

/**
 * The answer to one message, with the numbers that explain it.
 * <ul>
 *   <li>{@code memory}: false means a stateless call: nothing was loaded and nothing was saved.</li>
 *   <li>{@code historySent} / {@code historyDropped}: stored messages that were sent word for word, and those that were not.</li>
 *   <li>{@code storedMessages}: how many the store holds AFTER this turn. With {@code springai} this can go DOWN: that strategy evicts.</li>
 *   <li>{@code usage.inputTokens}: grows with every turn, because the history is sent again each time.</li>
 *   <li>{@code summary}, {@code summarisedMessages}: the summary sent in the system prompt and how many old messages it stands for.</li>
 *   <li>{@code summaryUsage}: tokens of the extra summarising call made in this turn (zeros when none was needed).</li>
 * </ul>
 */
public record SendResult(String conversationId, String user, String answer, boolean memory, String strategy, int historySent, int historyDropped,
                         int storedMessages, int window, int budget, int estimatedTokens, Usage usage, String finishReason, String store,
                         String summary, int summarisedMessages, Usage summaryUsage) {}
