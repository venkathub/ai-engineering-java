package com.aiengineering.tool_calling.domain.model;

/** What a tool gave back, as text for the model. {@code error} true means the call did not do what was asked. */
public record ToolOutput(String content, boolean error) {
    public static ToolOutput ok(String content) {
        return new ToolOutput(content, false);
    }

    public static ToolOutput failed(String content) {
        return new ToolOutput(content, true);
    }
}
