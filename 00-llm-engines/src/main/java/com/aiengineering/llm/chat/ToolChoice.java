package com.aiengineering.llm.chat;

/** How free the model is: {@code auto} (it decides), {@code any} (must call a tool), {@code tool} (must call the named one), {@code none} (must answer in text). */
public record ToolChoice(String mode, String name) {
    public static final ToolChoice AUTO = new ToolChoice("auto", null);
    public static final ToolChoice ANY = new ToolChoice("any", null);
    public static final ToolChoice NONE = new ToolChoice("none", null);

    public static ToolChoice tool(String name) {
        return new ToolChoice("tool", name);
    }
}
