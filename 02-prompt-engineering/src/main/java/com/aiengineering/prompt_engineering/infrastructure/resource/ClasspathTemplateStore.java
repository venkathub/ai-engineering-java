package com.aiengineering.prompt_engineering.infrastructure.resource;

import com.aiengineering.prompt_engineering.domain.port.TemplateStore;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Templates are {@code .st} files under {@code src/main/resources/prompts/}: reviewed in pull requests like any other change. */
@Component
public class ClasspathTemplateStore implements TemplateStore {
    // The name is built from our own constants and a validated version, but it is still checked: it becomes a file path.
    private static final Pattern NAME = Pattern.compile("[a-z0-9-]{1,60}");
    private static final Pattern VERSION_FILE = Pattern.compile(".*-v(\\d+)\\.st");

    @Override
    public String load(String name) {
        if (name == null || !NAME.matcher(name).matches()) throw new IllegalArgumentException("Unknown prompt template.");
        try {
            return new ClassPathResource("prompts/" + name + ".st").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("Unknown prompt template: " + name);
        }
    }

    @Override
    public List<String> versions(String family) {
        if (family == null || !NAME.matcher(family).matches()) return List.of();
        try {
            Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath:prompts/" + family + "-v*.st");
            return java.util.Arrays.stream(files)
                    .map(Resource::getFilename)
                    .map(n -> { Matcher m = VERSION_FILE.matcher(n == null ? "" : n); return m.matches() ? Integer.valueOf(m.group(1)) : null; })
                    .filter(java.util.Objects::nonNull)
                    .sorted(Comparator.naturalOrder())
                    .map(n -> "v" + n)
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }
}
