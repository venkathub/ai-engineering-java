package com.aiengineering.plainllm.engine;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Which engine answers right now: {@code springai}, {@code plain} or {@code sdk}.
 * <ul>
 *   <li><b>What</b>: a tiny thread-safe holder. The initial value comes from {@code app.llm.engine}; {@link #select} changes it at runtime.</li>
 *   <li><b>Why dynamic</b>: to compare engines on the same page without restarting. The choice is global to the running process and is
 *       NOT saved: after a restart the configured value applies again.</li>
 *   <li><b>Where it is read</b>: {@link EngineRouter} (to pick an adapter per call) and {@link EngineObservationFilter} (to label each model span).</li>
 * </ul>
 */
public final class EngineSwitch {
    public static final List<String> ALL = List.of("springai", "plain", "sdk");

    private final List<String> available;
    private final AtomicReference<String> current;

    public EngineSwitch(List<String> available, String initial) {
        this.available = List.copyOf(available);
        String start = initial == null || initial.isBlank() ? this.available.get(0) : initial.strip().toLowerCase();
        if (!this.available.contains(start)) throw new IllegalArgumentException("Unknown engine '" + initial + "'. Available: " + this.available);
        this.current = new AtomicReference<>(start);
    }

    public String current() {
        return current.get();
    }

    public List<String> available() {
        return available;
    }

    /** @throws IllegalArgumentException when the name is not one of {@link #available()} */
    public void select(String engine) {
        String e = engine == null ? "" : engine.strip().toLowerCase();
        if (!available.contains(e)) throw new IllegalArgumentException("Unknown engine. Choose one of " + available + ".");
        current.set(e);
    }
}
