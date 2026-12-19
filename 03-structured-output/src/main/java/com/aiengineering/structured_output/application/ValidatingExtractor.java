package com.aiengineering.structured_output.application;

import com.aiengineering.structured_output.domain.model.Attempt;
import com.aiengineering.structured_output.domain.model.Extracted;
import com.aiengineering.structured_output.domain.model.Outcome;
import com.aiengineering.structured_output.domain.model.StructuredMode;
import com.aiengineering.structured_output.domain.model.UnparseableOutput;
import com.aiengineering.structured_output.domain.model.Usage;
import com.aiengineering.structured_output.domain.rule.RetryMessage;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * The validate-then-retry loop shared by every extraction use case.
 * <ul>
 *   <li><b>What</b>: ask, parse, check the business rules; if they fail and retry is on, ask once more with the problems named.</li>
 *   <li><b>Why</b>: structured output guarantees SHAPE, not TRUTH. A reply can parse and still be wrong or incomplete.</li>
 *   <li><b>When</b>: after every structured call. <b>Which</b>: at most {@value #MAX_ATTEMPTS} attempts, because each retry costs tokens and time.</li>
 *   <li><b>How</b>: an unparseable reply is treated like a rule failure (retry with feedback). An upstream failure (network, 401) is NOT caught here.</li>
 * </ul>
 */
@Component
public class ValidatingExtractor {
    public static final int MAX_ATTEMPTS = 2;

    /** {@code ask} receives the user message (the text, or the text plus feedback) and calls the model. */
    public <T> Outcome<T> run(String text, boolean retry, Function<String, Extracted<T>> ask, Function<T, List<String>> rules) {
        List<Attempt<T>> attempts = new ArrayList<>();
        Usage total = Usage.NONE;
        String message = text;
        while (true) {
            Attempt<T> attempt;
            try {
                Extracted<T> got = ask.apply(message);
                attempt = new Attempt<>(got.value(), rules.apply(got.value()), null, got.usage());
            } catch (UnparseableOutput e) {
                attempt = new Attempt<>(null, List.of("the reply was not valid JSON for this type"), e.getMessage(), Usage.NONE);
            }
            attempts.add(attempt);
            total = total.plus(attempt.usage());
            if (attempt.violations().isEmpty() || !retry || attempts.size() >= MAX_ATTEMPTS) {
                return new Outcome<>(attempt.value(), attempt.violations(), attempt.violations().isEmpty(), List.copyOf(attempts), total, StructuredMode.PROMPT.label());
            }
            message = RetryMessage.build(text, attempt.violations());
        }
    }
}
