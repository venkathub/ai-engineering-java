package com.aiengineering.prompt_engineering.application;

import com.aiengineering.llm.chat.ChatOutcome;
import com.aiengineering.llm.chat.ChatRequest;
import com.aiengineering.llm.chat.LlmChat;
import com.aiengineering.prompt_engineering.domain.model.ChainResult;
import com.aiengineering.prompt_engineering.domain.model.ChainStep;
import com.aiengineering.prompt_engineering.domain.model.ClassifyResult;
import com.aiengineering.prompt_engineering.domain.model.OutputMode;
import com.aiengineering.prompt_engineering.domain.model.Usage;
import com.aiengineering.prompt_engineering.domain.rule.Inputs;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * <b>Prompt chaining</b>: two small calls instead of one big one. Step 1 rewrites the ticket as one neutral sentence; step 2 classifies THAT sentence.
 * <ul>
 *   <li><b>Why</b>: each step has one job, so each prompt is short and checkable, and step 1's output can be inspected or cached before step 2 runs.</li>
 *   <li><b>Cost</b>: always at least 2 calls, so more tokens and more latency than {@code /classify}. A chain also compounds errors: a fact lost in
 *       step 1 is gone for step 2. Use it when the steps differ in nature, not by default.</li>
 * </ul>
 */
@Service
public class ChainService {
    static final String REWRITE_SYSTEM = "Rewrite the support ticket as ONE neutral sentence that keeps every fact (amounts, product names, error text) "
            + "and removes greetings, anger and filler. Reply with the sentence only.";

    private final LlmChat llm;
    private final ClassifyService classify;

    public ChainService(LlmChat llm, ClassifyService classify) {
        this.llm = llm;
        this.classify = classify;
    }

    public ChainResult run(String ticket, boolean fewShot, OutputMode mode) {
        Inputs.text(ticket, Inputs.QUESTION_MAX);
        ChatOutcome first = llm.complete(new ChatRequest(REWRITE_SYSTEM, List.of(new com.aiengineering.llm.chat.Msg("user", ticket)), 600));   // hidden reasoning shares the cap
        String sentence = first.answer() == null ? "" : first.answer().strip();
        if (sentence.isEmpty()) sentence = ticket;   // never feed an empty hand-over to step 2
        Usage u1 = Usage.of(first);
        ClassifyResult second = classify.classify(sentence, fewShot, mode);
        return new ChainResult(List.of(
                new ChainStep("1 rewrite", ticket, sentence, u1),
                new ChainStep("2 classify", sentence, second.label() + (second.raw().isEmpty() ? "" : "   (model said: " + second.raw() + ")"), second.usage())),
                second.label(), u1.plus(second.usage()), mode.label());
    }
}
