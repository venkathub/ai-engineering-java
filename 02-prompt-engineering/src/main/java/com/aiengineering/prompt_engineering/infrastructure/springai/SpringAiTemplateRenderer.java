package com.aiengineering.prompt_engineering.infrastructure.springai;

import com.aiengineering.prompt_engineering.domain.port.TemplateRenderer;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;

/** Spring AI's {@code PromptTemplate}: replaces {name} placeholders with values. Values are inserted as-is, never re-parsed. */
@Component
public class SpringAiTemplateRenderer implements TemplateRenderer {
    @Override
    public String render(String template, Map<String, Object> variables) {
        return new PromptTemplate(template).render(variables);
    }
}
