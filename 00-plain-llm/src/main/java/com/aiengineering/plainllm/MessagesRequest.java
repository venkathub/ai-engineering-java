package com.aiengineering.plainllm;

import java.util.List;

/** What to send: system text (may be null), the turns, an output cap, and an optional temperature (null = provider default). */
public record MessagesRequest(String system, List<Turn> turns, int maxTokens, Double temperature) {
    public static MessagesRequest of(String system, String user, int maxTokens) {
        return new MessagesRequest(system, List.of(new Turn("user", user)), maxTokens, null);
    }
}
