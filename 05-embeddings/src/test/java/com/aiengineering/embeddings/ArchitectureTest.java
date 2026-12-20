package com.aiengineering.embeddings;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keeps the layering honest: a layer may only import what the rules below allow.
 *
 * <ul>
 *   <li><b>Why</b>: loose coupling erodes one convenient import at a time; this fails the build at the first one.</li>
 *   <li><b>How</b>: scans the {@code import} lines of every main source file (no extra library needed). Layers:
 *       {@code domain} (pure) &lt;- {@code application} (use cases) &lt;- {@code api} (HTTP); {@code infrastructure} implements the
 *       domain ports. Nothing depends on {@code api}; only infrastructure may use Spring AI.</li>
 * </ul>
 */
class ArchitectureTest {
    private static final String ROOT = "com.aiengineering.embeddings";
    private static final Path SRC = Path.of("src/main/java/com/aiengineering/embeddings");

    /** layer folder -> import prefixes it must NOT use. */
    private static final Map<String, List<String>> FORBIDDEN = Map.of(
            "domain", List.of("org.springframework", ROOT + ".api", ROOT + ".application", ROOT + ".infrastructure"),
            "application", List.of("org.springframework.ai", "org.springframework.web", "org.springframework.http", ROOT + ".api", ROOT + ".infrastructure"),
            "api", List.of("org.springframework.ai", ROOT + ".infrastructure"),
            "infrastructure", List.of(ROOT + ".api", ROOT + ".application"));

    @Test
    void layersOnlyImportWhatTheyMay() throws IOException {
        List<String> violations = new ArrayList<>();
        for (var layer : FORBIDDEN.entrySet()) {
            Path dir = SRC.resolve(layer.getKey());
            try (Stream<Path> files = Files.walk(dir)) {
                for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    for (String line : Files.readAllLines(f)) {
                        String t = line.trim();
                        if (!t.startsWith("import ")) continue;
                        String imported = t.substring("import ".length()).replace("static ", "").replace(";", "").trim();
                        for (String bad : layer.getValue()) {
                            if (imported.startsWith(bad)) violations.add(layer.getKey() + " must not import " + bad + "  <-  " + SRC.relativize(f) + ": " + imported);
                        }
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> "Layering violations:\n" + String.join("\n", violations));
    }

    @Test
    void noClassesLiveDirectlyInTheRootPackageExceptTheApplication() throws IOException {
        try (Stream<Path> files = Files.list(SRC)) {
            List<String> stray = files.filter(p -> p.toString().endsWith(".java"))
                    .map(p -> p.getFileName().toString())
                    .filter(n -> !n.equals("EmbeddingsApplication.java")).toList();
            assertTrue(stray.isEmpty(), () -> "Put these in a layer package: " + stray);
        }
    }

    /**
     * The provider stays swappable. The embedding call goes through Spring AI's provider-neutral types ({@code org.springframework.ai.embedding})
     * in the infrastructure layer only; which provider answers is chosen in {@code application.yml}. No class here may import a provider SDK,
     * a provider-specific Spring AI package, a chat model (this module generates no text) or a raw HTTP client.
     * <b>If this test fails</b>: keep the provider-specific part in configuration, or behind the {@code Embedder} port.
     */
    @Test
    void noClassNamesAProviderOrCallsHttpItself() throws IOException {
        List<String> forbidden = List.of("com.anthropic", "com.openai", "com.aiengineering.sdkllm", "com.aiengineering.plainllm", "com.aiengineering.llm",
                "org.springframework.ai.chat", "org.springframework.ai.anthropic", "org.springframework.ai.openai",
                "java.net.http", "org.springframework.web.client", "org.springframework.web.reactive");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SRC)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                for (String line : Files.readAllLines(f)) {
                    String t = line.trim();
                    if (!t.startsWith("import ")) continue;
                    String imported = t.substring("import ".length()).replace("static ", "").replace(";", "").trim();
                    if (forbidden.stream().anyMatch(imported::startsWith)) violations.add(SRC.relativize(f) + " imports " + imported);
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> "Provider-specific code does not belong in this module's classes:\n" + String.join("\n", violations));
    }
}
