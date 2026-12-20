package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.CitationCheck;
import com.aiengineering.rag_advanced.domain.model.Passage;
import com.aiengineering.rag_advanced.domain.rule.Citations;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Question step "check", after the model answered: which numbers does the answer cite, and were they really in the prompt? The rule
 * is {@link Citations}; this bean exists so the step is a line of its own in the API journal. It calls no model.
 */
@Component
public class CitationChecker {
    public CitationCheck check(String answer, List<Passage> passages) {
        return new CitationCheck(Citations.known(answer, passages), Citations.unknown(answer, passages), Citations.saysUnknown(answer));
    }
}
