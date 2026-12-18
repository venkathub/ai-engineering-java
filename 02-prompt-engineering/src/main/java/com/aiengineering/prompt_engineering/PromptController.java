package com.aiengineering.prompt_engineering;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Endpoints to play with templates, versions and few-shot classification.
 *
 * <ul>
 *   <li><b>What</b>: /prompts/render (see the prompt, no LLM cost), /summarize, /classify.</li>
 *   <li><b>Why</b>: seeing the rendered prompt is the fastest way to debug prompt problems.</li>
 *   <li><b>How</b>: {@link PromptTemplates} + {@link PromptRegistry} + {@link FewShotService}.</li>
 * </ul>
 */
@RestController
public class PromptController {

    public record SummarizeRequest(String text, String role, Integer maxWords, String version) {
    }

    public record ClassifyRequest(String ticket, boolean fewShot) {
    }

    private final PromptTemplates templates;
    private final PromptRegistry registry;
    private final FewShotService fewShot;
    private final ChatClient chatClient;

    public PromptController(PromptTemplates templates, PromptRegistry registry, FewShotService fewShot, ChatClient.Builder builder) {
        this.templates = templates;
        this.registry = registry;
        this.fewShot = fewShot;
        this.chatClient = builder.build();
    }

    private String prompt(SummarizeRequest r) {
        String name = (r.version() == null || r.version().isBlank()) ? registry.resolve("summarize") : "summarize-" + r.version();
        return templates.render(name, Map.of(
                "role", r.role() == null ? "technical writer" : r.role(),
                "maxWords", r.maxWords() == null ? 60 : r.maxWords(),
                "text", r.text()));
    }

    /**
     * Shows the final prompt WITHOUT calling the model.
     */
    @PostMapping("/prompts/render")
    public Map<String, String> render(@RequestBody SummarizeRequest r) {
        return Map.of("prompt", prompt(r));
    }

    @PostMapping("/summarize")
    public Map<String, String> summarize(@RequestBody SummarizeRequest r) {
        String p = prompt(r);
        return Map.of("prompt", p, "answer", chatClient.prompt().user(p).call().content());
    }

    @PostMapping("/classify")
    public Map<String, String> classify(@RequestBody ClassifyRequest r) {
        return Map.of("label", fewShot.classifyTicket(r.ticket(), r.fewShot()));
    }
}
