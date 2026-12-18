package com.aiengineering.llm_fundamentals;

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
 *       domain ports. Nothing depends on {@code api}; only infrastructure may touch provider SDKs.</li>
 * </ul>
 */
class ArchitectureTest {
    private static final String ROOT = "com.aiengineering.llm_fundamentals";
    private static final Path SRC = Path.of("src/main/java/com/aiengineering/llm_fundamentals");

    /** layer folder -> import prefixes it must NOT use. */
    private static final Map<String, List<String>> FORBIDDEN = Map.of(
            "domain", List.of("org.springframework", ROOT + ".api", ROOT + ".application", ROOT + ".infrastructure"),
            "application", List.of("org.springframework.ai", "org.springframework.web", "org.springframework.http", ROOT + ".api", ROOT + ".infrastructure"),
            "api", List.of("org.springframework.ai", ROOT + ".infrastructure"),
            "infrastructure", List.of(ROOT + ".api", ROOT + ".application"),
            "shared", List.of("org.springframework", ROOT + ".api", ROOT + ".application", ROOT + ".domain", ROOT + ".infrastructure"));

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
                    .filter(n -> !n.equals("LlmFundamentalsApplication.java")).toList();
            assertTrue(stray.isEmpty(), () -> "Put these in a layer package: " + stray);
        }
    }
}
