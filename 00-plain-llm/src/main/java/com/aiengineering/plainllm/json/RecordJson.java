package com.aiengineering.plainllm.json;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * Parses a model reply into a record (or a list of records) with Jackson, after removing a markdown fence if there is one.
 * <ul>
 *   <li>Missing and {@code null} properties become {@code null}. Unknown properties are ignored (models add extras).</li>
 *   <li>Enum names are matched ignoring case. A wrong type ("fifty" for a number), an unknown enum name, non-JSON text, or cut-off JSON throws {@link JsonReplyException}.</li>
 * </ul>
 */
public final class RecordJson {
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            // "billing" for BILLING: native output can differ in capitalisation (Anthropic docs). A wholly unknown name still fails.
            .enable(tools.jackson.databind.MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
            .build();

    private RecordJson() {}

    public static <T> T read(String reply, Class<T> type) {
        try {
            T value = MAPPER.readValue(stripFences(reply), type);
            if (value == null) throw new JsonReplyException("the reply was empty or the JSON literal null");
            return value;
        } catch (JsonReplyException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new JsonReplyException(shortReason(e));
        }
    }

    public static <T> List<T> readList(String reply, Class<T> element) {
        try {
            List<T> value = MAPPER.readValue(stripFences(reply), MAPPER.getTypeFactory().constructCollectionType(List.class, element));
            if (value == null) throw new JsonReplyException("the reply was empty or the JSON literal null");
            return value;
        } catch (JsonReplyException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new JsonReplyException(shortReason(e));
        }
    }

    /**
     * Reads the list wrapper that {@link RecordSchema#strictList} asks for: {@code {"items":[...]}}. Native structured output needs an object at the
     * top, so a list travels inside one.
     */
    public static <T> List<T> readItems(String reply, Class<T> element) {
        try {
            var items = MAPPER.readTree(stripFences(reply)).path("items");
            if (!items.isArray()) throw new JsonReplyException("the reply has no \"items\" array");
            return MAPPER.readValue(items.toString(), MAPPER.getTypeFactory().constructCollectionType(List.class, element));
        } catch (JsonReplyException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new JsonReplyException(shortReason(e));
        }
    }

    /** Removes a leading ```json (or ```) line and a trailing ``` line. Anything else is returned stripped of outer whitespace. */
    public static String stripFences(String raw) {
        if (raw == null) return "";
        String s = raw.strip();
        if (!s.startsWith("```")) return s;
        int nl = s.indexOf('\n');
        s = nl < 0 ? "" : s.substring(nl + 1).strip();
        return s.endsWith("```") ? s.substring(0, s.length() - 3).strip() : s;
    }

    private static String shortReason(Throwable t) {
        String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        int nl = m.indexOf('\n');
        if (nl >= 0) m = m.substring(0, nl);
        return m.length() > 200 ? m.substring(0, 200) + "..." : m;
    }
}
