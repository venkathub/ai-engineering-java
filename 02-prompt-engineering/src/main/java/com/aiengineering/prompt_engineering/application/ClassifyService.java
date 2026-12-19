package com.aiengineering.prompt_engineering.application;

import com.aiengineering.prompt_engineering.domain.model.ChatOutcome;
import com.aiengineering.prompt_engineering.domain.model.ChatRequest;
import com.aiengineering.prompt_engineering.domain.model.ClassifyResult;
import com.aiengineering.prompt_engineering.domain.model.Example;
import com.aiengineering.prompt_engineering.domain.model.Msg;
import com.aiengineering.prompt_engineering.domain.model.Usage;
import com.aiengineering.prompt_engineering.domain.port.ExampleStore;
import com.aiengineering.prompt_engineering.domain.port.LlmChat;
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
        Inputs.text(ticket, Inputs.QUESTION_MAX);
        List<Msg> messages = new ArrayList<>();
        int used = 0;
        if (fewShot) {
            for (Example e : examples.examples(SET)) {
                messages.add(new Msg("user", e.input()));
                messages.add(new Msg("assistant", e.label()));
                used++;
            }
        }
        messages.add(new Msg("user", ticket));
        log.debug("classify: fewShot={} -> {} example(s) replayed as earlier turns, {} message(s) sent", fewShot, used, messages.size());
        ChatOutcome out = llm.complete(new ChatRequest(SYSTEM, messages, null));
        return new ClassifyResult(Labels.parse(out.answer(), Labels.TICKET), out.answer() == null ? "" : out.answer().strip(), used, Usage.of(out));
    }
}
