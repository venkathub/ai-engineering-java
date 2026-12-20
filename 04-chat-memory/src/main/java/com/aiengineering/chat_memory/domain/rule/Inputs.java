package com.aiengineering.chat_memory.domain.rule;

/** Input limits, checked before the store is read and before any model call. Pure Java. */
public final class Inputs {
    public static final int MESSAGE_MAX = 4_000;
    public static final int WINDOW_MAX = 100;

    private Inputs() {}

    public static String message(String value) {
        if (value == null || value.isBlank() || value.length() > MESSAGE_MAX) {
            throw new IllegalArgumentException("Message must be 1 to " + MESSAGE_MAX + " characters.");
        }
        return value;
    }

    /** The window for this call: the caller's value when given, else the configured default. */
    public static int window(Integer requested, int fallback) {
        int w = requested == null ? fallback : requested;
        if (w < 0 || w > WINDOW_MAX) throw new IllegalArgumentException("Window must be 0 to " + WINDOW_MAX + " messages.");
        return w;
    }
}
