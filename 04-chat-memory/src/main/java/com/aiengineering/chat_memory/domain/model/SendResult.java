package com.aiengineering.chat_memory.domain.model;

/**
 * The answer to one message, with the numbers that explain it.
 * <ul>
 *   <li>{@code memory}: false means a stateless call: nothing was loaded and nothing was saved.</li>
 *   <li>{@code historySent} / {@code historyDropped}: stored messages that were sent again, and older ones the window left out.</li>
 *   <li>{@code storedMessages}: how many the store holds AFTER this turn (two more than before when memory is on).</li>
 *   <li>{@code usage.inputTokens}: grows with every turn, because the history is sent again each time.</li>
 * </ul>
 */
public record SendResult(String conversationId, String user, String answer, boolean memory, int historySent, int historyDropped,
                         int storedMessages, int window, int estimatedTokens, Usage usage, String finishReason, String store) {}
