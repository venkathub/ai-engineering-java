package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.model.GroundedPrompt;
import com.aiengineering.rag_advanced.domain.model.Passage;
import com.aiengineering.rag_advanced.domain.rule.PromptBuilder;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Question step "augment": the passages and the question become the prompt of the answer call. The wording is in
 * {@link PromptBuilder}; this bean exists so the step is a line of its own in the API journal. It calls no model.
 */
@Component
public class PromptAssembler {
    public GroundedPrompt grounded(String question, List<Passage> passages) {
        return PromptBuilder.grounded(question, passages);
    }
}
