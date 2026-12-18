package com.aiengineering.chat_memory;

import java.util.List;

/**
 * Decides which past messages to keep when history grows.
 *
 * <ul>
 *   <li><b>What</b>: policy interface for trimming or summarizing history.</li>
 *   <li><b>Why</b>: every resent message costs tokens and eventually exceeds the context window.</li>
 *   <li><b>When</b>: before each LLM call once history passes a threshold.</li>
 *   <li><b>Where</b>: between the memory repository and the prompt.</li>
 *   <li><b>Who</b>: AI engineer chooses the strategy per use case.</li>
 *   <li><b>Which</b>: options - last-N window, token budget, LLM-written summary of old turns.</li>
 *   <li><b>How</b>: implement {@link #trim}; compare answer quality and cost across strategies (module 13/14).</li>
 * </ul>
 */
public interface HistoryTrimmingStrategy {

    /** TODO(learner): implement SlidingWindow and Summarizing variants. */
    List<String> trim(List<String> messages, int maxTokens);
}
