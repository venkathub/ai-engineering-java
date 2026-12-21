package com.aiengineering.tool_calling.domain.rule;

import com.aiengineering.tool_calling.domain.model.Choice;
import com.aiengineering.tool_calling.domain.model.ToolDef;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Checks everything a caller sends before any model is called. A wrong value is an {@link IllegalArgumentException} with a sentence
 * that says what is allowed; the API answers 400 with it.
 */
public final class Inputs {
    private Inputs() {}

    public static final int QUESTION_MAX = 1_000;
    private static final Pattern CUSTOMER = Pattern.compile("C-[0-9]{1,4}");
    private static final Pattern TOOL_NAME = Pattern.compile("[a-z_]{1,40}");
    private static final Pattern APPROVAL = Pattern.compile("A-[0-9]{1,9}");
    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]");

    public static String customer(String raw) {
        if (raw == null || !CUSTOMER.matcher(raw).matches()) throw new IllegalArgumentException("customer must look like C-1.");
        return raw;
    }

    public static String question(String raw) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("question must not be empty.");
        if (raw.length() > QUESTION_MAX) throw new IllegalArgumentException("question must have at most " + QUESTION_MAX + " characters.");
        if (CONTROL.matcher(raw).find()) throw new IllegalArgumentException("question must not contain control characters.");
        return raw.strip();
    }

    public static String descriptions(String raw) {
        if (raw == null || raw.isBlank()) return "precise";
        if (!raw.equals("precise") && !raw.equals("bare")) throw new IllegalArgumentException("descriptions must be precise or bare.");
        return raw;
    }

    public static String toolName(String raw) {
        if (raw == null || !TOOL_NAME.matcher(raw).matches()) throw new IllegalArgumentException("tool must be a tool name such as order_status.");
        return raw;
    }

    public static String approvalId(String raw) {
        if (raw == null || !APPROVAL.matcher(raw).matches()) throw new IllegalArgumentException("An approval id looks like A-1.");
        return raw;
    }

    /** The tools to offer: all of them when none are named; a name the shop does not have is refused. */
    public static List<ToolDef> offered(List<String> names, List<ToolDef> all) {
        if (names == null) return all;
        Set<String> wanted = new LinkedHashSet<>();
        for (String name : names) wanted.add(toolName(name));
        List<ToolDef> out = new ArrayList<>();
        for (String name : wanted) {
            out.add(all.stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow(() -> new IllegalArgumentException("There is no tool named " + name + ".")));
        }
        return out;
    }

    public static Choice choice(String mode, String tool, List<ToolDef> offered) {
        String m = mode == null || mode.isBlank() ? "auto" : mode;
        switch (m) {
            case "auto", "none" -> {
                return new Choice(m, null);
            }
            case "any" -> {
                if (offered.isEmpty()) throw new IllegalArgumentException("choice any needs at least one tool on offer.");
                return new Choice(m, null);
            }
            case "tool" -> {
                String name = toolName(tool);
                if (offered.stream().noneMatch(t -> t.name().equals(name))) throw new IllegalArgumentException("choice tool needs the name of a tool on offer, not " + name + ".");
                return new Choice(m, name);
            }
            default -> throw new IllegalArgumentException("choice must be auto, any, tool or none.");
        }
    }

    public static int rounds(Integer raw, int fallback, int max) {
        int n = raw == null ? fallback : raw;
        if (n < 1 || n > max) throw new IllegalArgumentException("maxRounds must be 1 to " + max + ".");
        return n;
    }
}
