package com.aiengineering.trace;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.core.Ordered;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Records "what the model really received" for the x-ray view.
 *
 * <ul>
 *   <li><b>What</b>: a snapshot of the final prompt, split into layers: system prompt, memory, tool definitions, retrieved context, tool exchange, your message.</li>
 *   <li><b>Why</b>: a beginner sees a short question and a short answer, but the model gets a much bigger package. This makes that visible.</li>
 *   <li><b>When</b>: before every call to the model (a tool call makes a second round, so you may see round 2).</li>
 *   <li><b>Where</b>: last advisor in the chain, so earlier advisors (memory, RAG) have already added their parts.</li>
 *   <li><b>Who</b>: needs the trace id in the logging MDC; without it nothing is recorded.</li>
 *   <li><b>Which</b>: layers are guessed from message roles and well-known markers, so the split is a good teaching view, not an exact parser.</li>
 *   <li><b>How</b>: token counts are estimated as characters / 4 (the real counts come from the provider and show in the metrics).</li>
 * </ul>
 */
class PromptCaptureAdvisor implements CallAdvisor, StreamAdvisor {

    static final String[] ORDER = {"system", "memory", "tools", "context", "toolresult", "you"};
    private static final Map<String, String> LABELS = Map.of(
            "system", "System prompt", "memory", "Memory", "tools", "Tool definitions",
            "context", "Retrieved context", "toolresult", "Tool exchange", "you", "Your message");
    private static final String[] CONTEXT_MARKERS = {"Context information is below", "\nContext:\n"};

    private static final Logger log = LoggerFactory.getLogger(PromptCaptureAdvisor.class);

    private final TraceStore store;

    PromptCaptureAdvisor(TraceStore store) { this.store = store; }

    @Override public String getName() { return "PromptCaptureAdvisor"; }
    @Override public int getOrder() { return Ordered.LOWEST_PRECEDENCE - 100; }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        capture(request);
        return chain.nextCall(request);
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        capture(request);
        return chain.nextStream(request);
    }

    private void capture(ChatClientRequest request) {
        String traceId = MDC.get("traceId");
        if (traceId == null) return;
        TraceStore.Trace trace = store.get(traceId);
        if (trace == null) return;
        try {
            trace.addPrompt(segments(request));
        } catch (RuntimeException e) {
            // Never break the real request because the learning view failed; just say so in the log.
            log.debug("prompt snapshot skipped: {}", e.toString());
        }
    }

    static List<TraceStore.SegmentDto> segments(ChatClientRequest request) {
        Map<String, StringBuilder> parts = new LinkedHashMap<>();
        for (String k : ORDER) parts.put(k, new StringBuilder());
        List<Message> msgs = request.prompt().getInstructions();
        int lastUser = -1;
        for (int i = 0; i < msgs.size(); i++) if (msgs.get(i) instanceof UserMessage) lastUser = i;

        for (int i = 0; i < msgs.size(); i++) {
            Message m = msgs.get(i);
            String text = m.getText() == null ? "" : m.getText();
            if (m instanceof SystemMessage) {
                addSplit(parts, "system", text);
            } else if (m instanceof UserMessage && i == lastUser) {
                addSplit(parts, "you", text);
            } else if (i < lastUser) {
                add(parts, "memory", m.getMessageType().name().toLowerCase() + ": " + text);
            } else if (m instanceof AssistantMessage a) {
                java.util.Optional.ofNullable(a.getToolCalls()).orElse(List.of()).forEach(c -> add(parts, "toolresult", "model asked for " + c.name() + "(" + c.arguments() + ")"));
                if (!text.isBlank()) add(parts, "toolresult", "assistant: " + text);
            } else if (m instanceof ToolResponseMessage t) {
                java.util.Optional.ofNullable(t.getResponses()).orElse(List.of()).forEach(r -> add(parts, "toolresult", r.name() + " returned " + r.responseData()));
            }
        }
        if (request.prompt().getOptions() instanceof ToolCallingChatOptions tco) {
            java.util.Optional.ofNullable(tco.getToolCallbacks()).orElse(List.of()).forEach(cb -> add(parts, "tools",
                    cb.getToolDefinition().name() + ": " + cb.getToolDefinition().description() + " " + cb.getToolDefinition().inputSchema()));
        }
        return build(parts);
    }

    /**
     * The same layers for the engines that have no advisor (plain Java, official SDK): they attach {@code kind}/{@code text} pairs to their
     * model observation and the trace handler passes them here. Only system, memory and you are produced (those engines send no tools or retrieval).
     */
    static List<TraceStore.SegmentDto> fromLayers(List<Map<String, String>> layers) {
        Map<String, StringBuilder> parts = new LinkedHashMap<>();
        for (String k : ORDER) parts.put(k, new StringBuilder());
        for (Map<String, String> l : layers) {
            String kind = l.get("kind");
            if (parts.containsKey(kind)) addSplit(parts, kind, l.get("text"));
        }
        return build(parts);
    }

    private static List<TraceStore.SegmentDto> build(Map<String, StringBuilder> parts) {
        List<TraceStore.SegmentDto> out = new ArrayList<>();
        for (String k : ORDER) {
            String text = parts.get(k).toString().trim();
            if (text.isEmpty()) continue;
            out.add(new TraceStore.SegmentDto(k, LABELS.get(k), text.length(), Math.max(1, (text.length() + 3) / 4),
                    text.length() > TraceStore.MAX_TEXT ? text.substring(0, TraceStore.MAX_TEXT) + "..." : text));
        }
        return out;
    }

    private static void addSplit(Map<String, StringBuilder> parts, String kind, String text) {
        int idx = -1;
        for (String marker : CONTEXT_MARKERS) {
            int i = text.indexOf(marker);
            if (i >= 0 && (idx < 0 || i < idx)) idx = i;
        }
        if (idx < 0) { add(parts, kind, text); return; }
        add(parts, kind, text.substring(0, idx));
        add(parts, "context", text.substring(idx));
    }

    private static void add(Map<String, StringBuilder> parts, String kind, String text) {
        if (text == null || text.isBlank()) return;
        StringBuilder sb = parts.get(kind);
        if (sb.length() > 0) sb.append("\n");
        sb.append(text.trim());
    }
}
