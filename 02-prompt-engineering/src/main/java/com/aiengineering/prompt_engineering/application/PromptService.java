package com.aiengineering.prompt_engineering.application;

import com.aiengineering.prompt_engineering.domain.model.ChatOutcome;
import com.aiengineering.prompt_engineering.domain.model.ChatRequest;
import com.aiengineering.prompt_engineering.domain.model.RenderedPrompt;
import com.aiengineering.prompt_engineering.domain.model.SummaryResult;
import com.aiengineering.prompt_engineering.domain.model.Usage;
import com.aiengineering.prompt_engineering.domain.model.VersionInfo;
import com.aiengineering.prompt_engineering.domain.port.LlmChat;
import com.aiengineering.prompt_engineering.domain.port.TemplateRenderer;
import com.aiengineering.prompt_engineering.domain.port.TemplateStore;
import com.aiengineering.prompt_engineering.domain.rule.Delimiters;
import com.aiengineering.prompt_engineering.domain.rule.Inputs;
import com.aiengineering.prompt_engineering.domain.rule.Routing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * Templates, versions and A/B routing: the heart of "prompts are code".
 *
 * <ul>
 *   <li><b>What</b>: turns (template version + variables) into the final prompt, and optionally sends it to the model.</li>
 *   <li><b>Why</b>: a prompt change alters behaviour like a code change, so it needs a version, a rollback and a fair comparison.</li>
 *   <li><b>When</b>: every LLM call with more than one sentence of instruction.</li>
 *   <li><b>Where</b>: templates are files ({@code prompts/summarize-v1.st}); the active version and the A/B split are settings.</li>
 *   <li><b>Who</b>: prompt authors edit files; developers call {@link #render} and {@link #summarize}.</li>
 *   <li><b>Which version</b>: requested by the caller, else the A/B challenger (stable per {@code userKey}), else the active one.</li>
 *   <li><b>How</b>: validate inputs, fence the untrusted text, pick the version, render, (optionally) call the model.</li>
 * </ul>
 */
@Service
public class PromptService {
    private static final Logger log = LoggerFactory.getLogger(PromptService.class);
    public static final String SUMMARIZE = "summarize";

    private final TemplateStore store;
    private final TemplateRenderer renderer;
    private final LlmChat llm;
    private final String active;
    private final String abVersion;
    private final int abPercent;

    public PromptService(TemplateStore store, TemplateRenderer renderer, LlmChat llm,
                         @Value("${app.prompts.summarize-version:v1}") String active,
                         @Value("${app.prompts.ab.version:}") String abVersion,
                         @Value("${app.prompts.ab.percent:0}") int abPercent) {
        this.store = store;
        this.renderer = renderer;
        this.llm = llm;
        this.active = active;
        this.abVersion = abVersion == null || abVersion.isBlank() ? null : abVersion.trim();
        this.abPercent = Math.max(0, Math.min(100, abPercent));
    }

    /** Free: shows the exact prompt that {@link #summarize} would send. No model is called. */
    public RenderedPrompt render(String text, String role, Integer maxWords, String version, String userKey) {
        Inputs.text(text, Inputs.TEXT_MAX);
        String roleName = Inputs.role(role);
        int words = Inputs.maxWords(maxWords);
        String requested = Inputs.version(version);
        String key = Inputs.userKey(userKey);

        String chosen, source;
        if (requested != null) { chosen = requested; source = "requested"; }
        else if (abVersion != null && Routing.useChallenger(key, abPercent)) { chosen = abVersion; source = "ab-test"; }
        else { chosen = active; source = "active"; }
        List<String> known = store.versions(SUMMARIZE);
        if (!known.contains(chosen)) throw new IllegalArgumentException("Unknown version " + chosen + ". Available: " + known + ".");

        log.debug("prompt: template={} version={} chosen by={} (key={}, abPercent={})", SUMMARIZE, chosen, source, key, abPercent);
        String body = renderer.render(store.load(SUMMARIZE + "-" + chosen),
                Map.of("role", roleName, "maxWords", words, "text", Delimiters.fence(text)));
        return new RenderedPrompt(SUMMARIZE, chosen, source, body);
    }

    /** Costs tokens: renders, then asks the model. */
    public SummaryResult summarize(String text, String role, Integer maxWords, String version, String userKey) {
        RenderedPrompt prompt = render(text, role, maxWords, version, userKey);
        ChatOutcome out = llm.complete(ChatRequest.ofUser(null, prompt.text()));
        return new SummaryResult(prompt, out.answer(), Usage.of(out));
    }

    public VersionInfo versions() {
        return new VersionInfo(SUMMARIZE, store.versions(SUMMARIZE), active, abVersion, abPercent);
    }
}
