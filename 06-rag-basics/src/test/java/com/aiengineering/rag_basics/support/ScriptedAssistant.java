package com.aiengineering.rag_basics.support;

import com.aiengineering.rag_basics.domain.model.GroundedPrompt;
import com.aiengineering.rag_basics.domain.model.Reply;
import com.aiengineering.rag_basics.domain.port.Assistant;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** A chat model that says what the test tells it to and remembers every prompt it was given. */
public class ScriptedAssistant implements Assistant {
    public final List<GroundedPrompt> prompts = new ArrayList<>();
    private final Deque<String> answers = new ArrayDeque<>();
    public RuntimeException failure;

    public ScriptedAssistant willSay(String... texts) {
        answers.addAll(List.of(texts));
        return this;
    }

    @Override
    public Reply reply(GroundedPrompt prompt) {
        if (failure != null) throw failure;
        prompts.add(prompt);
        String text = answers.isEmpty() ? "It is in the first passage [1]." : answers.poll();
        return new Reply(text, 100 + prompts.size(), 10, "stop");
    }
}
