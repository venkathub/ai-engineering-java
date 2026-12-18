package com.aiengineering.llm_fundamentals.domain.model;

import java.util.List;

/** A conversation the caller assembles: system prompt, user/assistant turns, optional answer cap. Untrusted input. */
public record ConversationRequest(String system, List<Msg> messages, Integer maxTokens) {}
