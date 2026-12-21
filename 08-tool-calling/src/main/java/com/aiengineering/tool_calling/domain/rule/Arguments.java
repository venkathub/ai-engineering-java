package com.aiengineering.tool_calling.domain.rule;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks arguments the model wrote against the tool's schema, the same schema the model was shown.
 * <ul>
 *   <li><b>The model writes the arguments, so they are untrusted input</b>, like a form field from the internet. A schema in the
 *       request guides the model; it does not bind it.</li>
 *   <li><b>The answer is a sentence for the model</b>: which argument is wrong and what is expected. The model reads it as the
 *       tool's result and can correct the call.</li>
 *   <li><b>Only the part of JSON Schema these tools use</b>: required, type, enum, pattern, length and number limits, and no
 *       unknown fields. A real project takes a schema-validation library.</li>
 *   <li><b>A shape check is not an authorization check</b>: a well-formed order id can still be someone else's order. The tool
 *       decides that.</li>
 * </ul>
 */
public final class Arguments {
    private Arguments() {}

    /** A name given twice is refused: one reader could see the first value while the code uses the last. */
    private static final JsonMapper JSON = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    public static final int MAX_LENGTH = 2_000;

    /** The arguments as a JSON object; null when the text is not one. */
    public static JsonNode parse(String arguments) {
        if (arguments == null || arguments.length() > MAX_LENGTH) return null;
        try {
            JsonNode node = JSON.readTree(arguments.isBlank() ? "{}" : arguments);
            return node != null && node.isObject() ? node : null;
        } catch (JacksonException notJson) {
            return null;
        }
    }

    /**
     * What a call would do, as one text: the names in order, the free-text {@code reason} left out. Two requests with the same
     * identity ask for the same thing, however the JSON was spaced or ordered.
     */
    public static String identity(String arguments) {
        JsonNode node = parse(arguments);
        if (node == null) return arguments == null ? "" : arguments;
        Map<String, String> sorted = new TreeMap<>();
        for (String name : node.propertyNames()) {
            if (!"reason".equals(name)) sorted.put(name, node.get(name).toString());
        }
        return sorted.toString();
    }

    /** Null when the arguments fit the schema; otherwise every problem in one sentence. */
    public static String problem(String schemaJson, String arguments) {
        if (arguments != null && arguments.length() > MAX_LENGTH) return "The arguments are longer than " + MAX_LENGTH + " characters.";
        JsonNode args = parse(arguments);
        if (args == null) return "The arguments must be one JSON object.";
        JsonNode schema = JSON.readTree(schemaJson);
        JsonNode properties = schema.path("properties");
        List<String> problems = new ArrayList<>();
        for (JsonNode required : schema.path("required")) {
            if (!args.hasNonNull(required.asString())) problems.add(required.asString() + " is missing");
        }
        for (String name : args.propertyNames()) {
            JsonNode value = args.get(name);
            if (!properties.has(name)) {
                problems.add(name + " is not an argument of this tool");
                continue;
            }
            if (value.isNull()) continue;
            String wrong = wrong(properties.get(name), value);
            if (wrong != null) problems.add(name + " " + wrong);
        }
        return problems.isEmpty() ? null : String.join("; ", problems) + ".";
    }

    private static String wrong(JsonNode rule, JsonNode value) {
        String type = rule.path("type").asString("");
        switch (type) {
            case "string" -> {
                if (!value.isString()) return "must be text";
                String text = value.asString();
                if (rule.has("minLength") && text.strip().length() < rule.get("minLength").asInt()) return "must have at least " + rule.get("minLength").asInt() + " characters";
                if (rule.has("maxLength") && text.length() > rule.get("maxLength").asInt()) return "must have at most " + rule.get("maxLength").asInt() + " characters";
                if (rule.has("pattern") && !Pattern.compile(rule.get("pattern").asString()).matcher(text).matches()) return "does not have the expected form (" + rule.path("description").asString("see the schema") + ")";
                if (rule.has("enum")) {
                    List<String> allowed = new ArrayList<>();
                    rule.get("enum").forEach(e -> allowed.add(e.asString()));
                    if (!allowed.contains(text)) return "must be one of " + String.join(", ", allowed);
                }
            }
            case "number", "integer" -> {
                if (!value.isNumber()) return "must be a number, not text";
                if ("integer".equals(type) && !value.isIntegralNumber()) return "must be a whole number";
                double number;
                try {
                    number = value.asDouble();
                } catch (RuntimeException tooLarge) {   // a whole number with hundreds of digits does not fit a double
                    return "must be a finite number";
                }
                if (Double.isNaN(number) || Double.isInfinite(number)) return "must be a finite number";
                if (rule.has("minimum") && number < rule.get("minimum").asDouble()) return "must be at least " + rule.get("minimum").asString();
                if (rule.has("maximum") && number > rule.get("maximum").asDouble()) return "must be at most " + rule.get("maximum").asString();
            }
            case "boolean" -> {
                if (!value.isBoolean()) return "must be true or false";
            }
            default -> {
                return "has a type this check does not know";
            }
        }
        return null;
    }
}
