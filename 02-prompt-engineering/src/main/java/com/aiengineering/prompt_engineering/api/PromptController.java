package com.aiengineering.prompt_engineering.api;

import com.aiengineering.prompt_engineering.application.PromptService;
import com.aiengineering.prompt_engineering.domain.model.RenderedPrompt;
import com.aiengineering.prompt_engineering.domain.model.SummaryResult;
import com.aiengineering.prompt_engineering.domain.model.VersionInfo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Templates, versions and summaries.
 * <ul>
 *   <li>{@code POST /prompts/render}: the exact prompt, FREE (no model call). The fastest way to debug a prompt.</li>
 *   <li>{@code GET /prompts/versions}: which versions exist, which is active, how A/B traffic is split. Free.</li>
 *   <li>{@code POST /summarize}: render, then ask the model. Costs tokens.</li>
 * </ul>
 */
@RestController
public class PromptController {

    /** {@code version} and {@code userKey} are optional: no version means "active or A/B"; the key makes A/B stable per user. */
    public record SummarizeRequest(String text, String role, Integer maxWords, String version, String userKey) {}

    private final PromptService prompts;

    public PromptController(PromptService prompts) {
        this.prompts = prompts;
    }

    @PostMapping("/prompts/render")
    public RenderedPrompt render(@RequestBody SummarizeRequest r) {
        return prompts.render(r.text(), r.role(), r.maxWords(), r.version(), r.userKey());
    }

    @GetMapping("/prompts/versions")
    public VersionInfo versions() {
        return prompts.versions();
    }

    @PostMapping("/summarize")
    public SummaryResult summarize(@RequestBody SummarizeRequest r) {
        return prompts.summarize(r.text(), r.role(), r.maxWords(), r.version(), r.userKey());
    }
}
