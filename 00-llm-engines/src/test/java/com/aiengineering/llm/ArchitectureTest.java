package com.aiengineering.llm;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keeps this module loosely coupled inside: the contracts know no engine, and the three engines never import each other.
 * <ul>
 *   <li><b>Why</b>: "fix Spring AI's streaming" must not be able to break the plain-Java engine, and the topic modules (01 to 03) see only
 *       the contracts. Scans {@code import} lines, so no extra library is needed.</li>
 * </ul>
 */
class ArchitectureTest {
    private static final Path SRC = Path.of("src/main/java/com/aiengineering/llm");
    private static final String ROOT = "com.aiengineering.llm.";

    @Test
    void theContractsKnowNoEngine() throws IOException {
        List<String> violations = new ArrayList<>();
        for (String contracts : List.of("chat")) {
            scanDir(SRC.resolve(contracts), List.of(ROOT + "springai", ROOT + "plain", ROOT + "sdk", ROOT + "config", ROOT + "api", ROOT + "anthropic",
                    "org.springframework.ai", "com.anthropic", "com.openai"), violations);
        }
        assertTrue(violations.isEmpty(), () -> "Contracts must stay engine-free:\n" + String.join("\n", violations));
    }

    @Test
    void theEnginesAreIndependentSiblings() throws IOException {
        List<String> violations = new ArrayList<>();
        scanDir(SRC.resolve("plain"), List.of("org.springframework.ai", "com.anthropic", "com.openai", "com.aiengineering.sdkllm", ROOT + "springai", ROOT + "sdk"), violations);
        scanDir(SRC.resolve("sdk"), List.of("org.springframework.ai", ROOT + "springai", ROOT + "plain"), violations);
        scanDir(SRC.resolve("springai"), List.of(ROOT + "plain", ROOT + "sdk", "com.aiengineering.plainllm", "com.aiengineering.sdkllm", "com.anthropic", "com.openai"), violations);
        assertTrue(violations.isEmpty(), () -> "Engine coupling:\n" + String.join("\n", violations));
    }

    private static void scanDir(Path dir, List<String> forbidden, List<String> violations) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) scan(f, forbidden, violations);
        }
    }

    private static void scan(Path f, List<String> forbidden, List<String> violations) throws IOException {
        for (String line : Files.readAllLines(f)) {
            String t = line.trim();
            if (!t.startsWith("import ")) continue;
            String imported = t.substring("import ".length()).replace("static ", "").replace(";", "").trim();
            // The one exception: Spring AI's own tool_choice option takes the provider SDK's ToolChoice type, so its adapter has to name it.
            if (f.toString().contains("springai") && imported.startsWith("com.anthropic.models.messages.ToolChoice")) continue;
            for (String bad : forbidden) if (imported.startsWith(bad)) violations.add(SRC.relativize(f) + " must not import " + bad + ": " + imported);
        }
    }
}
