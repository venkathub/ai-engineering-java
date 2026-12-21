package com.aiengineering.llm.chat;

/**
 * <b>Port</b>: one model call with tools on offer, next to {@link LlmChat} for text-only calls.
 * <ul>
 *   <li><b>It never runs a tool.</b> It reports what the model asked for; the application decides and runs, then calls again with
 *       the results. That loop is the application's, which is the point of having this port.</li>
 *   <li><b>Claude only</b>: the three engines (Spring AI, plain Java, official SDK) speak Anthropic's tool format.</li>
 * </ul>
 */
public interface LlmToolChat {
    ToolOutcome complete(ToolRequest request);

    /** Which engine answers, for display. */
    String activeProvider();
}
