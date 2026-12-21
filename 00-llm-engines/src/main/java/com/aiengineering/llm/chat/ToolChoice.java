package com.aiengineering.llm.chat;

/** How free the model is: {@code auto} (it decides), {@code any} (must call a tool), {@code tool} (must call the named one), {@code none} (must answer in text). */
public record ToolChoice(String mode, String name) {
    /** Checked here, once, so the three engines cannot each do something different with a mode they do not know. */
    public ToolChoice {
        if (mode == null || !java.util.Set.of("auto", "any", "tool", "none").contains(mode)) {
            throw new IllegalArgumentException("Tool choice must be auto, any, tool or none, not " + mode + ".");
        }
        if ("tool".equals(mode) && (name == null || name.isBlank())) throw new IllegalArgumentException("Tool choice 'tool' needs the name of the tool.");
        if (!"tool".equals(mode)) name = null;
    }

    public static final ToolChoice AUTO = new ToolChoice("auto", null);
    public static final ToolChoice ANY = new ToolChoice("any", null);
    public static final ToolChoice NONE = new ToolChoice("none", null);

    public static ToolChoice tool(String name) {
        return new ToolChoice("tool", name);
    }
}
