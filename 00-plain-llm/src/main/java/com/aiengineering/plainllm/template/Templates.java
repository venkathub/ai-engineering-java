package com.aiengineering.plainllm.template;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {name} placeholders filled in ONE pass, with plain Java.
 * <b>Why one pass</b>: values are inserted as-is and never scanned again, so text such as "{role}" inside user data stays literal.
 * Unknown placeholders are left untouched; a missing variable fails fast instead of silently producing a broken prompt.
 */
public final class Templates {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]*)}");

    private Templates() {}

    public static String render(String template, Map<String, Object> variables) {
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            if (!variables.containsKey(name)) throw new IllegalArgumentException("Template variable not provided: " + name);
            m.appendReplacement(out, Matcher.quoteReplacement(String.valueOf(variables.get(name))));
        }
        m.appendTail(out);
        return out.toString();
    }
}
