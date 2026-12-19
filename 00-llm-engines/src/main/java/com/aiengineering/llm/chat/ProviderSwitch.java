package com.aiengineering.llm.chat;

import java.util.List;

/**
 * <b>What</b>: which PROVIDER answers the full-featured chat calls of modules 02 and 03 ({@code anthropic} or {@code openai}), changeable while the app runs.
 * <b>Why</b>: the engine switch picks HOW a provider is reached (Spring AI, plain Java, SDK); this picks WHICH provider, so the same page, the same
 * prompts and the same schemas can be run on Claude and on OpenAI. <b>Scope</b>: the whole running app; a restart returns to {@code anthropic}.
 */
public final class ProviderSwitch {
    public static final String ANTHROPIC = "anthropic";
    public static final String OPENAI = "openai";

    private final List<String> available;
    private volatile String current = ANTHROPIC;

    public ProviderSwitch(List<String> available) {
        this.available = List.copyOf(available);
    }

    public String current() {
        return current;
    }

    public List<String> available() {
        return available;
    }

    /** @throws IllegalArgumentException for a name that is not available in this app (a 400 on the endpoint). */
    public void select(String name) {
        if (name == null || !available.contains(name)) throw new IllegalArgumentException("provider must be one of " + available);
        this.current = name;
    }
}
