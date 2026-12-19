package com.aiengineering.prompt_engineering.application;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.prompt_engineering.domain.model.ClassifyResult;
import com.aiengineering.prompt_engineering.domain.model.NativeAnswers;
import com.aiengineering.prompt_engineering.domain.model.OutputMode;
import com.aiengineering.prompt_engineering.domain.rule.NativeSchemas;
import com.aiengineering.plainllm.json.JsonReplyException;
import com.aiengineering.prompt_engineering.domain.model.Example;
import com.aiengineering.llm.chat.Msg;
import com.aiengineering.prompt_engineering.domain.model.Usage;
import com.aiengineering.prompt_engineering.domain.port.ExampleStore;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.prompt_engineering.domain.rule.Inputs;
import com.aiengineering.prompt_engineering.domain.rule.Labels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Zero-shot vs few-shot classification of support tickets.
 *
 * <ul>
 *   <li><b>What</b>: zero-shot = only the instruction; few-shot = the instruction plus worked examples before the real input.</li>
 *   <li><b>Why</b>: examples teach format and edge cases without fine-tuning, at the price of extra input tokens on every call.</li>
 *   <li><b>When</b>: zero-shot first; add examples when answers are inconsistent or in the wrong format.</li>
 *   <li><b>Where</b>: examples are a file ({@code examples/tickets.txt}), so experts can edit them without a deploy of Java code.</li>
 *   <li><b>Which</b>: the examples are replayed as earlier user/assistant turns, which models imitate strongly.</li>
 *   <li><b>How</b>: build the message list, call the model, then CHECK the reply with {@link Labels#parse}.</li>
 * </ul>
 */
@Service
public class ClassifyService {
    private static final Logger log = LoggerFactory.getLogger(ClassifyService.class);
    static final String SYSTEM = "Classify the support ticket as exactly one of: BILLING, TECHNICAL, OTHER. Reply with the label only.";
    static final String SET = "tickets";

    private final LlmChat llm;
    private final ExampleStore examples;

    public ClassifyService(LlmChat llm, ExampleStore examples) {
        this.llm = llm;
        this.examples = examples;
    }

    public List<Example> examples() {
        return examples.examples(SET);
    }

    public ClassifyResult classify(String ticket, boolean fewShot) {
        return classify(ticket, fewShot, OutputMode.PROMPT);
    }

    public ClassifyResult classify(String ticket, boolean fewShot, OutputMode mode) {
        Inputs.text(ticket, Inputs.QUESTION_MAX);
        boolean nativeMode = mode == OutputMode.NATIVE;
        List<Msg> messages = new ArrayList<>();
        int used = 0;
        if (fewShot) {
            for (Example e : examples.examples(SET)) {
                messages.add(new Msg("user", e.input()));
                // In native mode the earlier answers are shown in the same JSON shape the model must now produce.
                messages.add(new Msg("assistant", nativeMode ? "{\"label\":\"" + e.label() + "\"}" : e.label()));
                used++;
            }
        }
        messages.add(new Msg("user", ticket));
        log.debug("classify: fewShot={} -> {} example(s) replayed as earlier turns, {} message(s) sent", fewShot, used, messages.size());
        ChatRequest request = new ChatRequest(SYSTEM, messages, null);
        if (nativeMode) return nativeResult(llm.complete(request.withSchema(NativeSchemas.label(Labels.TICKET))), used);
        ChatOutcome out = llm.complete(request);
        return new ClassifyResult(Labels.parse(out.answer(), Labels.TICKET), out.answer() == null ? "" : out.answer().strip(), used, Usage.of(out));
    }

    /** The provider returned {@code {"label": ...}} constrained to the allowed set; a stop that cut the reply short is reported, never parsed. */
    private ClassifyResult nativeResult(ChatOutcome out, int used) {
        String raw = out.answer() == null ? "" : out.answer().strip();
        String problem = NativeReplies.problem(out);
        if (problem != null) return new ClassifyResult(Labels.UNPARSEABLE, problem + ": " + raw, used, Usage.of(out), OutputMode.NATIVE.label());
        try {
            String label = NativeReplies.read(out, NativeAnswers.Label.class).label();
            // Checked anyway: the grammar should make this impossible, but a label outside the set must never leave this class.
            return new ClassifyResult(Labels.TICKET.contains(label) ? label : Labels.UNPARSEABLE, raw, used, Usage.of(out), OutputMode.NATIVE.label());
        } catch (JsonReplyException e) {
            return new ClassifyResult(Labels.UNPARSEABLE, raw, used, Usage.of(out), OutputMode.NATIVE.label());
        }
    }
}
