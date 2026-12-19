package com.aiengineering.prompt_engineering.domain.model;

import java.util.List;

/**
 * What we ask the model: an optional system prompt, the turns, and an optional output cap.
 * WHY a domain type: the use cases never see Spring AI's {@code Prompt}/{@code Message} classes.
 */
public record ChatRequest(String system, List<Msg> messages, Integer maxTokens) {
    public static ChatRequest ofUser(String system, String text) {
        return new ChatRequest(system, List.of(new Msg("user", text)), null);
    }
}
