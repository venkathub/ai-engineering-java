package com.aiengineering.prompt_engineering.application;

import com.aiengineering.prompt_engineering.domain.model.ChatOutcome;
import com.aiengineering.prompt_engineering.domain.model.ChatRequest;
import com.aiengineering.prompt_engineering.domain.model.ReasoningResult;
import com.aiengineering.prompt_engineering.domain.model.Usage;
import com.aiengineering.prompt_engineering.domain.port.LlmChat;
import com.aiengineering.prompt_engineering.domain.port.TemplateRenderer;
import com.aiengineering.prompt_engineering.domain.port.TemplateStore;
import com.aiengineering.prompt_engineering.domain.rule.Inputs;
import com.aiengineering.prompt_engineering.domain.rule.Reasoning;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Chain-of-thought: ask the model to write its steps before the answer.
 *
 * <ul>
 *   <li><b>What</b>: two templates for the same question: {@code reason-direct} (answer only) and {@code reason-cot} (steps, then {@code ANSWER:}).</li>
 *   <li><b>Why</b>: on multi-step problems, writing the steps often gives a more reliable answer.</li>
 *   <li><b>Cost</b>: the steps are output tokens you pay for, and they add latency. The result carries the token counts so you can see the price.</li>
 *   <li><b>Note</b>: current Claude models may reason internally even in direct mode (hidden reasoning also counts as output tokens),
 *       so the visible difference can be smaller than with older models. Measure, do not assume.</li>
 *   <li><b>How</b>: render the template, call the model, split the reply at {@code ANSWER:} ({@link Reasoning#split}).</li>
 * </ul>
 */
@Service
public class ReasoningService {
    private static final Logger log = LoggerFactory.getLogger(ReasoningService.class);

    private final LlmChat llm;
    private final TemplateStore store;
    private final TemplateRenderer renderer;

    public ReasoningService(LlmChat llm, TemplateStore store, TemplateRenderer renderer) {
        this.llm = llm;
        this.store = store;
        this.renderer = renderer;
    }

    public ReasoningResult solve(String question, boolean stepByStep) {
        Inputs.text(question, Inputs.QUESTION_MAX);
        String name = stepByStep ? "reason-cot" : "reason-direct";
        String prompt = renderer.render(store.load(name), Map.of("question", question));
        log.debug("reasoning: template={} (stepByStep={})", name, stepByStep);
        ChatOutcome out = llm.complete(ChatRequest.ofUser(null, prompt));
        Usage usage = Usage.of(out);
        if (!stepByStep) return new ReasoningResult("direct", "", out.answer() == null ? "" : out.answer().strip(), usage);
        String[] parts = Reasoning.split(out.answer());
        return new ReasoningResult("step-by-step", parts[0], parts[1], usage);
    }
}
