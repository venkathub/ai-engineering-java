package com.aiengineering.plainllm;

import com.aiengineering.plainllm.tools.ToolCall;
import com.aiengineering.plainllm.tools.ToolMessagesRequest;
import com.aiengineering.plainllm.tools.ToolReply;
import com.aiengineering.plainllm.tools.ToolResult;
import com.aiengineering.plainllm.tools.ToolTurn;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tool calling as Anthropic's Messages API spells it, in one place.
 * <ul>
 *   <li><b>Request</b>: {@code tools: [{name, description, input_schema}]} and {@code tool_choice: {type: auto|any|tool|none}}.</li>
 *   <li><b>The model asks</b>: an assistant message whose {@code content} holds {@code {type: tool_use, id, name, input}} blocks,
 *       with {@code stop_reason: tool_use}.</li>
 *   <li><b>The results go back</b> as a <i>user</i> message of {@code {type: tool_result, tool_use_id, content, is_error}} blocks.
 *       There is no "tool" role in this API.</li>
 * </ul>
 */
public final class ToolWire {
    private ToolWire() {}

    static String body(JsonMapper json, String model, ToolMessagesRequest req) {
        ObjectNode root = json.createObjectNode();
        root.put("model", model);
        root.put("max_tokens", req.maxTokens());
        if (req.system() != null && !req.system().isBlank()) root.put("system", req.system());
        if (!req.tools().isEmpty()) {
            ArrayNode tools = root.putArray("tools");
            for (var t : req.tools()) {
                ObjectNode tool = tools.addObject().put("name", t.name()).put("description", t.description());
                tool.set("input_schema", json.readTree(t.inputSchema()));
            }
            ObjectNode choice = root.putObject("tool_choice").put("type", req.choice().mode());
            if ("tool".equals(req.choice().mode())) choice.put("name", req.choice().name());
            if (!req.parallel() && !"none".equals(req.choice().mode())) choice.put("disable_parallel_tool_use", true);
        }
        ArrayNode messages = root.putArray("messages");
        for (ToolTurn turn : req.turns()) {
            switch (turn) {
                case ToolTurn.User u -> messages.addObject().put("role", "user").put("content", u.text());
                case ToolTurn.Assistant a -> {
                    ArrayNode content = messages.addObject().put("role", "assistant").putArray("content");
                    if (a.text() != null && !a.text().isBlank()) content.addObject().put("type", "text").put("text", a.text());   // an empty text block is refused
                    for (ToolCall c : a.calls()) {
                        content.addObject().put("type", "tool_use").put("id", c.id()).put("name", c.name()).set("input", input(json, c.arguments()));
                    }
                }
                case ToolTurn.Results r -> {
                    ArrayNode content = messages.addObject().put("role", "user").putArray("content");
                    for (ToolResult result : r.results()) {
                        ObjectNode block = content.addObject().put("type", "tool_result").put("tool_use_id", result.callId()).put("content", result.content());
                        if (result.error()) block.put("is_error", true);
                    }
                }
            }
        }
        return root.toString();
    }

    /** The arguments exactly as the model wrote them. Text that is not a JSON object is sent as an empty object: the API accepts nothing else. */
    private static JsonNode input(JsonMapper json, String arguments) {
        try {
            JsonNode node = json.readTree(arguments == null || arguments.isBlank() ? "{}" : arguments);
            return node.isObject() ? node : json.createObjectNode();
        } catch (RuntimeException notJson) {
            return json.createObjectNode();
        }
    }

    static ToolReply reply(JsonNode json) {
        StringBuilder text = new StringBuilder();
        List<ToolCall> calls = new ArrayList<>();
        for (JsonNode block : json.path("content")) {
            String type = block.path("type").asString("");
            if ("text".equals(type) && block.hasNonNull("text")) text.append(block.get("text").asString());
            if ("tool_use".equals(type)) calls.add(new ToolCall(block.path("id").asString(""), block.path("name").asString(""), block.path("input").toString()));
        }
        JsonNode usage = json.path("usage");
        return new ToolReply(text.toString(), calls, usage.path("input_tokens").asLong(0), usage.path("output_tokens").asLong(0), json.path("stop_reason").asString(""));
    }

    /** The conversation as plain turns for the trace: what was asked for and what came back, in words. */
    public static List<Turn> forTrace(List<ToolTurn> turns) {
        List<Turn> out = new ArrayList<>();
        for (ToolTurn turn : turns) {
            switch (turn) {
                case ToolTurn.User u -> out.add(new Turn("user", u.text()));
                case ToolTurn.Assistant a -> {
                    StringBuilder line = new StringBuilder(a.text() == null ? "" : a.text());
                    for (ToolCall c : a.calls()) line.append(line.isEmpty() ? "" : " ").append("[calls ").append(c.name()).append(' ').append(c.arguments()).append(']');
                    out.add(new Turn("assistant", line.toString()));
                }
                case ToolTurn.Results r -> {
                    StringBuilder line = new StringBuilder();
                    for (ToolResult result : r.results()) {
                        line.append(line.isEmpty() ? "" : " ").append("[result of ").append(result.name()).append(result.error() ? " (error)" : "").append(": ").append(result.content()).append(']');
                    }
                    out.add(new Turn("user", line.toString()));
                }
            }
        }
        return out;
    }
}
