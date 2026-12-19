package com.aiengineering.prompt_engineering.application;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.prompt_engineering.domain.model.NativeAnswers;
import com.aiengineering.prompt_engineering.domain.model.OutputMode;
import com.aiengineering.prompt_engineering.domain.model.ReasoningResult;
import com.aiengineering.prompt_engineering.domain.rule.NativeSchemas;
import com.aiengineering.plainllm.json.JsonReplyException;
import com.aiengineering.prompt_engineering.domain.model.Usage;
import com.aiengineering.llm.chat.LlmChat;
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
        return solve(question, stepByStep, OutputMode.PROMPT);
    }

    public ReasoningResult solve(String question, boolean stepByStep, OutputMode mode) {
        Inputs.text(question, Inputs.QUESTION_MAX);
        if (mode == OutputMode.NATIVE) return solveNative(question, stepByStep);
        String name = stepByStep ? "reason-cot" : "reason-direct";
        String prompt = renderer.render(store.load(name), Map.of("question", question));
        log.debug("reasoning: template={} (stepByStep={})", name, stepByStep);
        ChatOutcome out = llm.complete(ChatRequest.ofUser(null, prompt));
        Usage usage = Usage.of(out);
        if (!stepByStep) return new ReasoningResult("direct", "", out.answer() == null ? "" : out.answer().strip(), usage);
        String[] parts = Reasoning.split(out.answer());
        return new ReasoningResult("step-by-step", parts[0], parts[1], usage);
    }

    /** Native: the provider returns {@code {"steps":[...],"answer":"..."}}, so nothing is split out of text and there is no {@code ANSWER:} marker to forget. */
    private ReasoningResult solveNative(String question, boolean stepByStep) {
        String name = stepByStep ? "reason-cot-native" : "reason-direct-native";
        String prompt = renderer.render(store.load(name), Map.of("question", question));
        log.debug("reasoning: template={} (stepByStep={}, native)", name, stepByStep);
        ChatOutcome out = llm.complete(ChatRequest.ofUser(null, prompt).withSchema(NativeSchemas.reasoning()));
        Usage usage = Usage.of(out);
        String mode = stepByStep ? "step-by-step" : "direct";
        String problem = NativeReplies.problem(out);
        if (problem != null) return new ReasoningResult(mode, problem, "", usage, OutputMode.NATIVE.label());
        try {
            var r = NativeReplies.read(out, NativeAnswers.Reasoning.class);
            String steps = r.steps() == null ? "" : String.join("\n", r.steps());
            return new ReasoningResult(mode, stepByStep ? steps : "", r.answer() == null ? "" : r.answer().strip(), usage, OutputMode.NATIVE.label());
        } catch (JsonReplyException e) {
            return new ReasoningResult(mode, "the reply was not valid JSON: " + e.getMessage(), "", usage, OutputMode.NATIVE.label());
        }
    }
}
