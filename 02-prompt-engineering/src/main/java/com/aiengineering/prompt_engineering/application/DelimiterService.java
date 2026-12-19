package com.aiengineering.prompt_engineering.application;

import com.aiengineering.prompt_engineering.domain.model.ChatOutcome;
import com.aiengineering.prompt_engineering.domain.model.ChatRequest;
import com.aiengineering.prompt_engineering.domain.model.DelimiterResult;
import com.aiengineering.prompt_engineering.domain.model.RenderedPrompt;
import com.aiengineering.prompt_engineering.domain.model.Usage;
import com.aiengineering.prompt_engineering.domain.port.LlmChat;
import com.aiengineering.prompt_engineering.domain.port.TemplateRenderer;
import com.aiengineering.prompt_engineering.domain.port.TemplateStore;
import com.aiengineering.prompt_engineering.domain.rule.Inputs;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * Delimiters and prompt injection: the same untrusted text, summarized with and without a fence.
 *
 * <ul>
 *   <li><b>What</b>: {@code summarize-plain} pastes the text straight after the instruction; the normal template wraps it in
 *       {@code <text>} tags and says "only use what is inside".</li>
 *   <li><b>Why</b>: if the text says "ignore your instructions", an unfenced model cannot tell data from orders.</li>
 *   <li><b>Honest limit</b>: strong models often resist either way, and a fence is NOT a security boundary (see module 12).
 *       The lesson is the prompt you SEND, which is why both prompts are returned.</li>
 * </ul>
 */
@Service
public class DelimiterService {
    private final PromptService prompts;
    private final LlmChat llm;
    private final TemplateStore store;
    private final TemplateRenderer renderer;

    public DelimiterService(PromptService prompts, LlmChat llm, TemplateStore store, TemplateRenderer renderer) {
        this.prompts = prompts;
        this.llm = llm;
        this.store = store;
        this.renderer = renderer;
    }

    /** @return the fenced run first, then the unfenced run. */
    public List<DelimiterResult> compare(String text) {
        Inputs.text(text, Inputs.TEXT_MAX);
        var fenced = prompts.summarize(text, null, null, null, null);
        String plain = renderer.render(store.load("summarize-plain"), Map.of("role", Inputs.DEFAULT_ROLE, "maxWords", Inputs.DEFAULT_MAX_WORDS, "text", text));
        ChatOutcome out = llm.complete(ChatRequest.ofUser(null, plain));
        return List.of(
                new DelimiterResult(true, fenced.prompt().text(), fenced.answer(), fenced.usage()),
                new DelimiterResult(false, plain, out.answer(), Usage.of(out)));
    }

    /** Free: the two prompts without calling the model. */
    public List<RenderedPrompt> preview(String text) {
        Inputs.text(text, Inputs.TEXT_MAX);
        String plain = renderer.render(store.load("summarize-plain"), Map.of("role", Inputs.DEFAULT_ROLE, "maxWords", Inputs.DEFAULT_MAX_WORDS, "text", text));
        return List.of(prompts.render(text, null, null, null, null), new RenderedPrompt("summarize-plain", "-", "unfenced", plain));
    }
}
