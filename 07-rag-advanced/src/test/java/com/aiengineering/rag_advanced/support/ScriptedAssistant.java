package com.aiengineering.rag_advanced.support;

import com.aiengineering.rag_advanced.domain.model.GroundedPrompt;
import com.aiengineering.rag_advanced.domain.model.Reply;
import com.aiengineering.rag_advanced.domain.port.Assistant;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * A chat model that says what the test tells it to and remembers every prompt it was given. It tells the four kinds of call apart by
 * their system prompt, so a test can script the rewrite, the expansion, the rerank and the answer separately.
 * Unscripted, it behaves like a model that adds nothing: the question comes back unchanged, no other wording, no readable scores.
 */
public class ScriptedAssistant implements Assistant {
    public enum Kind { REWRITE, EXPAND, RERANK, ANSWER }

    public final List<GroundedPrompt> prompts = new ArrayList<>();
    public final List<Kind> kinds = new ArrayList<>();
    private final Deque<String> rewrites = new ArrayDeque<>();
    private final Deque<String> expansions = new ArrayDeque<>();
    private final Deque<String> scores = new ArrayDeque<>();
    private final Deque<String> answers = new ArrayDeque<>();
    public RuntimeException failure;

    public ScriptedAssistant rewritesTo(String... texts) {
        rewrites.addAll(List.of(texts));
        return this;
    }

    public ScriptedAssistant expandsTo(String... texts) {
        expansions.addAll(List.of(texts));
        return this;
    }

    public ScriptedAssistant scores(String... texts) {
        scores.addAll(List.of(texts));
        return this;
    }

    public ScriptedAssistant willSay(String... texts) {
        answers.addAll(List.of(texts));
        return this;
    }

    public long count(Kind kind) {
        return kinds.stream().filter(k -> k == kind).count();
    }

    public GroundedPrompt last(Kind kind) {
        for (int i = kinds.size() - 1; i >= 0; i--) if (kinds.get(i) == kind) return prompts.get(i);
        throw new AssertionError("no " + kind + " call was made");
    }

    public static Kind kindOf(GroundedPrompt prompt) {
        String system = prompt.system() == null ? "" : prompt.system();
        if (system.startsWith("You rewrite the last question")) return Kind.REWRITE;
        if (system.startsWith("You write search queries")) return Kind.EXPAND;
        if (system.startsWith("You judge how well")) return Kind.RERANK;
        return Kind.ANSWER;
    }

    @Override
    public Reply reply(GroundedPrompt prompt) {
        if (failure != null) throw failure;
        Kind kind = kindOf(prompt);
        prompts.add(prompt);
        kinds.add(kind);
        String text = switch (kind) {
            case REWRITE -> rewrites.isEmpty() ? prompt.user().substring(prompt.user().lastIndexOf("Last question: ") + 15) : rewrites.poll();
            case EXPAND -> expansions.isEmpty() ? "" : expansions.poll();
            case RERANK -> scores.isEmpty() ? "I cannot score these." : scores.poll();
            case ANSWER -> answers.isEmpty() ? "It is in the first passage [1]." : answers.poll();
        };
        return new Reply(text, 100 + prompts.size(), 10, "stop");
    }
}
