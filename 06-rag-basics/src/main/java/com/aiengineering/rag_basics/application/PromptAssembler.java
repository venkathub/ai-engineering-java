package com.aiengineering.rag_basics.application;

import com.aiengineering.rag_basics.domain.model.GroundedPrompt;
import com.aiengineering.rag_basics.domain.model.Hit;
import com.aiengineering.rag_basics.domain.model.PromptStyle;
import com.aiengineering.rag_basics.domain.rule.PromptBuilder;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Question step "augment", the "A" of RAG: the used chunks and the question become the prompt. The wording is in {@link PromptBuilder};
 * this bean exists so the step is a line of its own in the API journal, between retrieving and calling the model. It calls no model.
 */
@Component
public class PromptAssembler {
    /** The prompt that carries the numbered passages. */
    public GroundedPrompt grounded(String question, List<Hit> used, PromptStyle style) {
        return PromptBuilder.grounded(question, used, style);
    }

    /** The bare question, for the comparison without documents. */
    public GroundedPrompt plain(String question) {
        return PromptBuilder.plain(question);
    }
}
