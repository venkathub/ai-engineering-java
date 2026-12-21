package com.aiengineering.llm.chat;

/** One tool as the model is told about it: a name, a description (the model's only manual) and the JSON schema of its arguments, as text. */
public record ToolSpec(String name, String description, String inputSchema) {
    private static final tools.jackson.databind.json.JsonMapper JSON = new tools.jackson.databind.json.JsonMapper();

    /** Checked here, once: a schema that is not a JSON object would otherwise fail in three different ways, one per engine. */
    public ToolSpec {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("A tool needs a name.");
        if (description == null) description = "";
        boolean object;
        try {
            object = inputSchema != null && JSON.readTree(inputSchema).isObject();
        } catch (RuntimeException notJson) {
            object = false;
        }
        if (!object) throw new IllegalArgumentException("The input schema of tool " + name + " must be a JSON object.");
    }
}
