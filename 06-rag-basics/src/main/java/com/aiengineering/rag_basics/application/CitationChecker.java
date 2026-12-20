package com.aiengineering.rag_basics.application;

import com.aiengineering.rag_basics.domain.model.CitationCheck;
import com.aiengineering.rag_basics.domain.model.Hit;
import com.aiengineering.rag_basics.domain.rule.Citations;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Question step "check", after the model answered: which numbers does the answer cite, and were they really in the prompt? The rule is
 * {@link Citations}; this bean exists so the step is a line of its own in the API journal. A model's citation is text like any other,
 * so it is checked by code and never taken on trust. It calls no model.
 */
@Component
public class CitationChecker {
    public CitationCheck check(String answer, List<Hit> used) {
        return new CitationCheck(Citations.known(answer, used), Citations.unknown(answer, used), Citations.saysUnknown(answer));
    }
}
