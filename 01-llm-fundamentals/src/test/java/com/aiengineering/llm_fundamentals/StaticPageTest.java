package com.aiengineering.llm_fundamentals;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The lab page looks things up by id, so two elements with one id silently break it: the script finds the FIRST one.
 * (This once hid the Providers results inside a price input.) Cheap to check, expensive to find by eye.
 */
class StaticPageTest {
    @Test
    void everyIdOnThePageIsUnique() throws IOException {
        String html = Files.readString(Path.of("src/main/resources/static/index.html"));
        Matcher m = Pattern.compile("<[a-zA-Z][^>]*?\\sid=\"([^\"]+)\"").matcher(html);
        Set<String> seen = new HashSet<>(), dupes = new TreeSet<>();
        while (m.find()) if (!seen.add(m.group(1))) dupes.add(m.group(1));
        assertThat(dupes).as("ids used more than once").isEmpty();
    }
}
