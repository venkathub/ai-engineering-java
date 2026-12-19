package com.aiengineering.plainllm.json;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collection;
import java.util.stream.Collectors;

/**
 * A JSON schema from a Java record, by reflection. A small, readable stand-in for what Spring AI's {@code BeanOutputConverter} generates.
 * <ul>
 *   <li>Supported: String, boolean, integer types, decimal types (BigDecimal, double, float), enums (their names become {@code enum}),
 *       Lists of those, and nested records.</li>
 *   <li>Every property is listed under {@code required}: the model must emit the key, and "not in the text" is expressed as {@code null}.</li>
 * </ul>
 * Anything else is refused loudly, so a new field type is a conscious decision rather than a silently wrong schema.
 */
public final class RecordSchema {
    private RecordSchema() {}

    public static String of(Class<?> type) {
        StringBuilder sb = new StringBuilder();
        write(sb, type, type);
        return sb.toString();
    }

    public static String ofList(Class<?> element) {
        return "{\"type\":\"array\",\"items\":" + of(element) + "}";
    }

    /**
     * The STRICT form, for provider-native structured output (Anthropic {@code output_config.format}, OpenAI {@code strict}): every object has
     * {@code additionalProperties:false} and lists all its keys under {@code required}; "not in the text" is {@code anyOf [X, null]} (the plain
     * form above says {@code type:[X,null]}, which the native grammar does not take); no numeric or length constraints.
     */
    public static String strictOf(Class<?> type) {
        StringBuilder sb = new StringBuilder();
        writeStrict(sb, type, type, false, new java.util.ArrayDeque<>());
        return sb.toString();
    }

    /** A list cannot be the top of a native schema (it must be an object), so it travels as {@code {"items":[...]}}; read it with {@code RecordJson.readItems}. */
    public static String strictList(Class<?> element) {
        StringBuilder sb = new StringBuilder("{\"type\":\"object\",\"properties\":{\"items\":{\"type\":\"array\",\"items\":");
        writeStrict(sb, element, element, true, new java.util.ArrayDeque<>());
        return sb.append("}},\"required\":[\"items\"],\"additionalProperties\":false}").toString();
    }

    /** @param bare true = without the "or null" alternative (a list element, or a top-level object, is never null) */
    private static void writeStrict(StringBuilder sb, Class<?> raw, Type generic, boolean bare, java.util.Deque<Class<?>> path) {
        // A nested record is required and never null (it is inlined where it is used); an optional one would need anyOf, which the plain form does not do either.
        if (!bare && !isRecord(raw)) { sb.append("{\"anyOf\":["); writeStrict(sb, raw, generic, true, path); sb.append(",{\"type\":\"null\"}]}"); return; }
        if (raw == String.class) { sb.append("{\"type\":\"string\"}"); return; }
        if (raw == boolean.class || raw == Boolean.class) { sb.append("{\"type\":\"boolean\"}"); return; }
        if (isInteger(raw)) { sb.append("{\"type\":\"integer\"}"); return; }
        if (raw == BigDecimal.class || raw == double.class || raw == Double.class || raw == float.class || raw == Float.class) { sb.append("{\"type\":\"number\"}"); return; }
        if (raw.isEnum()) {
            String names = java.util.Arrays.stream(raw.getEnumConstants()).map(c -> "\"" + ((Enum<?>) c).name() + "\"").collect(Collectors.joining(","));
            sb.append("{\"type\":\"string\",\"enum\":[").append(names).append("]}");
            return;
        }
        if (Collection.class.isAssignableFrom(raw)) {
            Type item = generic instanceof ParameterizedType pt ? pt.getActualTypeArguments()[0] : Object.class;
            if (!(item instanceof Class<?> itemClass)) throw new IllegalArgumentException("Unsupported list element type: " + item);
            sb.append("{\"type\":\"array\",\"items\":");
            writeStrict(sb, itemClass, itemClass, true, path);
            sb.append('}');
            return;
        }
        if (raw.isRecord()) {
            // The provider's grammar takes no recursive schemas, and inlining one never ends: say so instead of overflowing the stack.
            if (path.contains(raw)) throw new IllegalArgumentException("A native schema cannot be recursive: " + raw.getSimpleName() + " contains itself (path: "
                    + path.stream().map(Class::getSimpleName).collect(Collectors.joining(" > ")) + " > " + raw.getSimpleName() + ")");
            path.addLast(raw);
            RecordComponent[] parts = raw.getRecordComponents();
            sb.append("{\"type\":\"object\",\"properties\":{");
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(parts[i].getName()).append("\":");
                if (isRecord(parts[i].getType()) && parts[i].isAnnotationPresent(MayBeAbsent.class)) {
                    sb.append("{\"anyOf\":[");
                    writeStrict(sb, parts[i].getType(), parts[i].getGenericType(), true, path);
                    sb.append(",{\"type\":\"null\"}]}");
                } else {
                    writeStrict(sb, parts[i].getType(), parts[i].getGenericType(), false, path);
                }
            }
            path.removeLast();
            sb.append("},\"required\":[")
              .append(java.util.Arrays.stream(parts).map(p -> "\"" + p.getName() + "\"").collect(Collectors.joining(",")))
              .append("],\"additionalProperties\":false}");
            return;
        }
        throw new IllegalArgumentException("Unsupported type for a schema: " + raw.getName());
    }

    private static boolean isRecord(Class<?> c) { return c.isRecord(); }

    private static void write(StringBuilder sb, Class<?> raw, Type generic) {
        if (raw == String.class) { sb.append("{\"type\":[\"string\",\"null\"]}"); return; }
        if (raw == boolean.class || raw == Boolean.class) { sb.append("{\"type\":[\"boolean\",\"null\"]}"); return; }
        if (isInteger(raw)) { sb.append("{\"type\":[\"integer\",\"null\"]}"); return; }
        if (raw == BigDecimal.class || raw == double.class || raw == Double.class || raw == float.class || raw == Float.class) {
            sb.append("{\"type\":[\"number\",\"null\"]}");
            return;
        }
        if (raw.isEnum()) {
            String names = java.util.Arrays.stream(raw.getEnumConstants()).map(c -> "\"" + ((Enum<?>) c).name() + "\"").collect(Collectors.joining(","));
            sb.append("{\"type\":[\"string\",\"null\"],\"enum\":[").append(names).append(",null]}");
            return;
        }
        if (Collection.class.isAssignableFrom(raw)) {
            Type item = generic instanceof ParameterizedType pt ? pt.getActualTypeArguments()[0] : Object.class;
            if (!(item instanceof Class<?> itemClass)) throw new IllegalArgumentException("Unsupported list element type: " + item);
            sb.append("{\"type\":[\"array\",\"null\"],\"items\":");
            write(sb, itemClass, itemClass);
            sb.append('}');
            return;
        }
        if (raw.isRecord()) {
            RecordComponent[] parts = raw.getRecordComponents();
            sb.append("{\"type\":\"object\",\"properties\":{");
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(parts[i].getName()).append("\":");
                write(sb, parts[i].getType(), parts[i].getGenericType());
            }
            sb.append("},\"required\":[")
              .append(java.util.Arrays.stream(parts).map(p -> "\"" + p.getName() + "\"").collect(Collectors.joining(",")))
              .append("]}");
            return;
        }
        throw new IllegalArgumentException("Unsupported type for a schema: " + raw.getName());
    }

    private static boolean isInteger(Class<?> c) {
        return c == int.class || c == Integer.class || c == long.class || c == Long.class || c == short.class || c == Short.class || c == BigInteger.class;
    }

}
