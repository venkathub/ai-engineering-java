package com.aiengineering.prompt_engineering.domain.port;

import com.aiengineering.prompt_engineering.domain.model.ChatOutcome;
import com.aiengineering.prompt_engineering.domain.model.ChatRequest;

/**
 * Port: "send this conversation to a language model and give me its answer".
 * WHY a port: use cases can be tested with a plain fake, and the provider can change without touching them.
 */
public interface LlmChat {
    ChatOutcome complete(ChatRequest request);
}
