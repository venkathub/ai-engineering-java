package com.aiengineering.chat_memory.domain.model;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * How the history is cut down before it is sent. Four answers to the same question: "the history no longer fits, or costs too much; what now?"
 * <ul>
 *   <li>{@link #WINDOW}: the last N messages. Cheap and predictable; forgets everything older.</li>
 *   <li>{@link #TOKENS}: as many recent messages as fit a token budget. Follows cost, which is what you pay for; ten short messages and
 *       ten long ones are no longer treated alike.</li>
 *   <li>{@link #SUMMARY}: old turns are replaced by a summary the model writes; recent turns stay word for word. Keeps the gist of the whole
 *       conversation, at the price of an extra model call now and then, and of whatever the summary left out.</li>
 *   <li>{@link #SPRING_AI}: Spring AI's own {@code MessageWindowChatMemory}. Also a window, with one big difference: it DELETES what falls out
 *       of the window when a turn is saved, while the three above keep everything and only limit what is sent.</li>
 * </ul>
 */
public enum Strategy {
    WINDOW("window"), TOKENS("tokens"), SUMMARY("summary"), SPRING_AI("springai");

    private final String wire;

    Strategy(String wire) {
        this.wire = wire;
    }

    /** The name used in requests and results. */
    public String wire() {
        return wire;
    }

    public static List<String> names() {
        return Arrays.stream(values()).map(Strategy::wire).toList();
    }

    /** Missing means {@link #WINDOW}. An unknown name is a 400, never a silent default. */
    public static Strategy parse(String value) {
        if (value == null || value.isBlank()) return WINDOW;
        String v = value.trim().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(s -> s.wire.equals(v)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Strategy must be one of " + names() + "."));
    }
}
