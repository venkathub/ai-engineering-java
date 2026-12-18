package com.aiengineering.agents;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Non-agentic workflow patterns - try these BEFORE a free-form agent.
 *
 * <ul>
 *   <li><b>What</b>: fixed multi-step LLM pipelines written in plain Java.</li>
 *   <li><b>Why</b>: predictable cost, easy testing, easier debugging than open-ended agents.</li>
 *   <li><b>When</b>: the steps are known in advance.</li>
 *   <li><b>Where</b>: service layer.</li>
 *   <li><b>Who</b>: developer controls the flow; LLM only fills each step.</li>
 *   <li><b>Which</b>: chaining, routing, parallelization (evaluator-optimizer = learner stretch goal).</li>
 *   <li><b>How</b>: one method per pattern below.</li>
 * </ul>
 */
@Service
public class WorkflowPatterns {
    private static final Logger log = LoggerFactory.getLogger(WorkflowPatterns.class);


    private final ChatClient chatClient;

    public WorkflowPatterns(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    private String ask(String prompt) { return chatClient.prompt().user(prompt).call().content(); }

    /** Chain: draft -> critique -> rewrite. Each step's output feeds the next. */
    public List<String> chain(String topic) {
        log.debug("workflow CHAIN: 3 sequential calls (draft -> critique -> rewrite); each output feeds the next");
        String draft = ask("Write a 3-sentence explanation of: " + topic);
        String critique = ask("List 2 concrete weaknesses of this text, briefly:\n" + draft);
        String better = ask("Rewrite the text fixing these weaknesses. Keep it to 3 sentences.\nText:\n" + draft + "\nWeaknesses:\n" + critique);
        return List.of(draft, critique, better);
    }

    /** Route: classify the request, then use a specialised prompt. */
    public String route(String request) {
        log.debug("workflow ROUTE: step 1 classify the request");
        String kind = ask("Classify as exactly one word: CODE, MATH or GENERAL.\nRequest: " + request).trim().toUpperCase();
        log.debug("workflow ROUTE: classified as {} -> using a specialised prompt", kind);
        String specialised = switch (kind) {
            case "CODE" -> "You are a senior Java engineer. Answer concisely with a code example.\n";
            case "MATH" -> "You are a math tutor. Show brief steps.\n";
            default -> "You are a helpful assistant. Be brief.\n";
        };
        return "[route=" + kind + "] " + ask(specialised + request);
    }

    /** Parallelize: independent calls run concurrently on virtual threads, then merge. */
    public List<String> parallelize(List<String> inputs) {
        log.debug("workflow PARALLEL: {} independent calls on virtual threads", inputs.size());
        if (inputs.size() > 8) throw new IllegalArgumentException("max 8 inputs");
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<String>> futures = inputs.stream().map(in -> pool.submit(() -> ask("Summarize in 10 words: " + in))).toList();
            return futures.stream().map(f -> { try { return f.get(); } catch (Exception e) { throw new IllegalStateException(e); } }).toList();
        }
    }
}
