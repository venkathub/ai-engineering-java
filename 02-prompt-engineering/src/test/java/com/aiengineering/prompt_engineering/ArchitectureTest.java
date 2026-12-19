package com.aiengineering.prompt_engineering;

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
    private static final String ROOT = "com.aiengineering.prompt_engineering";
    private static final Path SRC = Path.of("src/main/java/com/aiengineering/prompt_engineering");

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
                    .filter(n -> !n.equals("PromptEngineeringApplication.java")).toList();
            assertTrue(stray.isEmpty(), () -> "Put these in a layer package: " + stray);
        }
    }

    /**
     * The two engines are siblings: neither may import the other, and the plain engine must not use Spring AI at all.
     * That is what makes "plain Java" a fair comparison rather than a wrapper around the same framework.
     */
    @Test
    void theThreeEnginesAreIndependentSiblings() throws IOException {
        List<String> violations = new ArrayList<>();
        Path plain = SRC.resolve("infrastructure/plain");
        Path springai = SRC.resolve("infrastructure/springai");
        String inf = ROOT + ".infrastructure.";
        // plain Java: no Spring AI, no Anthropic SDK, no sibling engine
        if (Files.exists(plain)) scan(plain, List.of("org.springframework.ai", "com.anthropic", "com.aiengineering.sdkllm", inf + "springai"), violations);
        // Spring AI: none of the framework-free engines
        if (Files.exists(springai)) scan(springai, List.of(inf + "plain", "com.aiengineering.plainllm", "com.aiengineering.sdkllm", "com.anthropic"), violations);
        assertTrue(violations.isEmpty(), () -> "Engine coupling:\n" + String.join("\n", violations));
    }

    /**
     * The "one place to fix a model problem" rule. Sending a request to a model (HTTP, SDK clients, Spring AI chat clients, keys, retries,
     * retired-model fallback) lives in module 00-llm-engines. This module may only use its contracts ({@code com.aiengineering.llm}) and
     * the framework-free helpers for its own topic (engine switch, JSON schema, templates, model holders).
     * <b>If this test fails</b>: move the model-calling code into 00-llm-engines instead of loosening the list.
     */
    @Test
    void modelCallsLiveOnlyInTheSharedLlmModule() throws IOException {
        List<String> forbidden = List.of("com.anthropic", "com.openai", "com.aiengineering.sdkllm",
                "org.springframework.ai.chat.client", "org.springframework.ai.chat.model", "org.springframework.ai.anthropic", "org.springframework.ai.openai",
                "java.net.http", "org.springframework.web.client", "org.springframework.web.reactive");
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SRC)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                for (String line : Files.readAllLines(f)) {
                    String t = line.trim();
                    if (!t.startsWith("import ")) continue;
                    String imported = t.substring("import ".length()).replace("static ", "").replace(";", "").trim();
                    boolean plainClient = imported.matches("com\\.aiengineering\\.plainllm\\.[A-Z]\\w*");   // AnthropicMessages, OpenAiChatCompletions, Reply...
                    if (plainClient || forbidden.stream().anyMatch(imported::startsWith)) violations.add(SRC.relativize(f) + " imports " + imported);
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> "Model-call code belongs in 00-llm-engines:\n" + String.join("\n", violations));
    }

    private static void scan(Path dir, List<String> forbidden, List<String> violations) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                for (String line : Files.readAllLines(f)) {
                    String t = line.trim();
                    if (!t.startsWith("import ")) continue;
                    String imported = t.substring("import ".length()).replace("static ", "").replace(";", "").trim();
                    for (String bad : forbidden) if (imported.startsWith(bad)) violations.add(SRC.relativize(f) + " must not import " + bad + ": " + imported);
                }
            }
        }
    }
}
