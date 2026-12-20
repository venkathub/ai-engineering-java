package com.aiengineering.rag_basics.domain.model;

import java.util.List;

/**
 * The same question answered through Spring AI's {@code QuestionAnswerAdvisor}.
 *
 * @param modelCalled false when the advisor retrieved nothing; this module then returns the fixed "I don't know" reply and pays for no model call
 * @param prompt      the user message the advisor built (its own template with the retrieved chunks pasted in); there is no system prompt
 */
public record FrameworkAnswer(String question, String answer, boolean modelCalled, List<Hit> hits, GroundedPrompt prompt, int inputTokens, int outputTokens) {}
