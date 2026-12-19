package com.aiengineering.prompt_engineering.infrastructure.resource;

import com.aiengineering.prompt_engineering.domain.model.Example;
import com.aiengineering.prompt_engineering.domain.port.ExampleStore;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Few-shot examples live in {@code examples/<set>.txt}, one per line as {@code LABEL|input text}.
 * Blank lines and lines starting with {@code #} are ignored. WHY a file: domain experts own the examples, not the Java developers.
 */
@Component
public class ClasspathExampleStore implements ExampleStore {
    private static final Pattern SET = Pattern.compile("[a-z0-9-]{1,40}");

    @Override
    public List<Example> examples(String set) {
        if (set == null || !SET.matcher(set).matches()) throw new IllegalArgumentException("Unknown example set.");
        try {
            String raw = new ClassPathResource("examples/" + set + ".txt").getContentAsString(StandardCharsets.UTF_8);
            List<Example> out = new ArrayList<>();
            for (String line : raw.split("\\R")) {
                String t = line.strip();
                if (t.isEmpty() || t.startsWith("#")) continue;
                int bar = t.indexOf('|');
                if (bar <= 0 || bar == t.length() - 1) throw new IllegalStateException("Bad example line (want LABEL|text): " + t);
                out.add(new Example(t.substring(bar + 1).strip(), t.substring(0, bar).strip()));
            }
            return out;
        } catch (IOException e) {
            throw new IllegalArgumentException("Unknown example set: " + set);
        }
    }
}
