package com.aiengineering.plainllm.tools;

/**
 * How free the model is to use tools: {@code auto} (it decides), {@code any} (it must call some tool), {@code tool} (it must call
 * the named one), {@code none} (it must answer in text).
 */
public record ToolChoice(String mode, String name) {
    public static final ToolChoice AUTO = new ToolChoice("auto", null);
    public static final ToolChoice ANY = new ToolChoice("any", null);
    public static final ToolChoice NONE = new ToolChoice("none", null);

    public static ToolChoice tool(String name) {
        return new ToolChoice("tool", name);
    }
}
