package com.aiengineering.prompt_engineering.domain.rule;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The strict JSON schemas sent to the provider in native mode. Pure Java, hand-written because the allowed labels are DATA (a set), not a Java enum.
 * Strict = {@code additionalProperties:false} and every key required, the dialect the provider's grammar accepts.
 */
public final class NativeSchemas {
    private NativeSchemas() {}

    /** {@code {"label": <one of the allowed values>}}: the model cannot answer with a label that is not in the set. Sorted, so the schema is stable between calls. */
    public static String label(Set<String> allowed) {
        if (allowed == null || allowed.isEmpty()) throw new IllegalArgumentException("a label schema needs at least one allowed value");
        String values = new TreeSet<>(allowed).stream().map(NativeSchemas::quote).collect(Collectors.joining(","));
        return "{\"type\":\"object\",\"properties\":{\"label\":{\"type\":\"string\",\"enum\":[" + values + "]}},\"required\":[\"label\"],\"additionalProperties\":false}";
    }

    /** {@code {"steps": [...], "answer": "..."}}: the reasoning and the final answer are separate fields, so nothing has to be split out of the text. */
    public static String reasoning() {
        return "{\"type\":\"object\",\"properties\":{\"steps\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}},\"answer\":{\"type\":\"string\"}},"
                + "\"required\":[\"steps\",\"answer\"],\"additionalProperties\":false}";
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
