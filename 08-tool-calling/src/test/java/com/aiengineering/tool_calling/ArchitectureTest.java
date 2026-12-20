package com.aiengineering.tool_calling;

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
 *       domain ports. Nothing depends on {@code api}; only infrastructure may use Spring AI or the shared chat engines.</li>
 * </ul>
 */
class ArchitectureTest {
    private static final String ROOT = "com.aiengineering.tool_calling";
    private static final Path SRC = Path.of("src/main/java/com/aiengineering/tool_calling");

    /** layer folder -> import prefixes it must NOT use. */
    private static final Map<String, List<String>> FORBIDDEN = Map.of(
            "domain", List.of("org.springframework", "com.aiengineering.llm", ROOT + ".api", ROOT + ".application", ROOT + ".infrastructure"),
            "application", List.of("org.springframework.ai", "org.springframework.web", "org.springframework.http", "org.springframework.jdbc", "com.aiengineering.llm",
                    ROOT + ".api", ROOT + ".infrastructure"),
            "api", List.of("org.springframework.ai", "org.springframework.jdbc", "com.aiengineering.llm", ROOT + ".infrastructure"),
            "infrastructure", List.of(ROOT + ".api", ROOT + ".application"));

    @Test
    void layersOnlyImportWhatTheyMay() throws IOException {
        List<String> violations = new ArrayList<>();
        for (var layer : FORBIDDEN.entrySet()) {
            Path dir = SRC.resolve(layer.getKey());
            try (Stream<Path> files = Files.walk(dir)) {
                for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    for (String imported : imports(f)) {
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
                    .filter(n -> !n.equals("ToolCallingApplication.java")).toList();
            assertTrue(stray.isEmpty(), () -> "Put these in a layer package: " + stray);
        }
    }

    /**
     * The providers stay swappable. Embeddings and the vector store are reached through Spring AI's provider-neutral types, the chat model
     * through {@code 00-llm-engines}; which provider answers is chosen in {@code application.yml} and by the engine switch. No class here
     * may import a provider SDK, a provider-specific Spring AI package or a raw HTTP client.
     * <b>If this test fails</b>: keep the provider-specific part in configuration, or behind a port.
     */
    @Test
    void noClassNamesAProviderOrCallsHttpItself() throws IOException {
        List<String> forbidden = List.of("com.anthropic", "com.openai", "com.aiengineering.sdkllm", "com.aiengineering.plainllm",
                "org.springframework.ai.anthropic", "org.springframework.ai.openai", "java.net.http", "org.springframework.web.client", "org.springframework.web.reactive");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SRC)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                for (String imported : imports(f)) {
                    if (forbidden.stream().anyMatch(imported::startsWith)) violations.add(SRC.relativize(f) + " imports " + imported);
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> "Provider-specific code does not belong in this module's classes:\n" + String.join("\n", violations));
    }

    private static List<String> imports(Path file) throws IOException {
        List<String> all = new ArrayList<>();
        for (String line : Files.readAllLines(file)) {
            String t = line.trim();
            if (t.startsWith("import ")) all.add(t.substring("import ".length()).replace("static ", "").replace(";", "").trim());
        }
        return all;
    }
}
