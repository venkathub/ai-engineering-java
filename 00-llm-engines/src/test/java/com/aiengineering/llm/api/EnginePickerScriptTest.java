package com.aiengineering.llm.api;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** The engine badge script ships with this module, and every lesson page that has the badge loads it instead of carrying its own copy. */
class EnginePickerScriptTest {
    @Test
    void theScriptIsServedFromTheClasspathAndTakesItsEndpointFromTheTag() throws IOException {
        try (var in = getClass().getResourceAsStream("/static/llmkit/engine-picker.js")) {
            assertThat(in).as("static/llmkit/engine-picker.js").isNotNull();
            String js = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(js).contains("currentScript").contains("data-url").contains("/engine");
        }
    }

    @Test
    void noLessonPageKeepsItsOwnCopyOfTheBadge() throws IOException {
        for (String page : new String[]{"01-llm-fundamentals", "02-prompt-engineering", "03-structured-output"}) {
            Path html = Path.of("..", page, "src/main/resources/static/index.html");
            String s = Files.readString(html);
            assertThat(s).as(page).contains("/llmkit/engine-picker.js").doesNotContain("Could not switch engine");
        }
    }
}
