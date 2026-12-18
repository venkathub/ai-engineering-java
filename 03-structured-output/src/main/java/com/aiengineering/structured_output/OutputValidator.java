package com.aiengineering.structured_output;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Validates LLM output before it reaches business logic.
 *
 * <ul>
 *   <li><b>What</b>: Bean Validation checks plus a currency sanity check.</li>
 *   <li><b>Why</b>: models can hallucinate or omit fields; never trust, always verify.</li>
 *   <li><b>When</b>: immediately after every structured call.</li>
 *   <li><b>Where</b>: between the AI layer and the domain layer.</li>
 *   <li><b>Who</b>: engineers + domain experts define the rules.</li>
 *   <li><b>Which</b>: fail closed - reject or route to human review instead of guessing.</li>
 *   <li><b>How</b>: jakarta.validation Validator. TODO(learner): check line items sum to the total.</li>
 * </ul>
 */
@Component
public class OutputValidator {
    private static final Logger log = LoggerFactory.getLogger(OutputValidator.class);


    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    public List<String> validate(InvoiceData data) {
        var violations = new java.util.ArrayList<>(validator.validate(data).stream()
                .map(v -> v.getPropertyPath() + " " + v.getMessage()).sorted().toList());
        log.debug("validating extracted invoice: {} bean-validation violation(s) so far", violations.size());
        if (data.currency() != null && !data.currency().matches("[A-Z]{3}")) {
            violations.add("currency must be a 3-letter ISO code");
        }
        return violations;
    }
}
