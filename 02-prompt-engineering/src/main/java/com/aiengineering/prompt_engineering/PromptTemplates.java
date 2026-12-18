package com.aiengineering.prompt_engineering;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Loads and renders prompt templates from classpath files.
 *
 * <ul>
 *   <li><b>What</b>: central place that turns a template + variables into the final prompt text.</li>
 *   <li><b>Why</b>: hard-coded prompt strings scattered in code are untestable and un-reviewable.</li>
 *   <li><b>When</b>: every LLM call that has more than one sentence of instruction.</li>
 *   <li><b>Where</b>: templates live in src/main/resources/prompts/*.st.</li>
 *   <li><b>Who</b>: prompt authors edit .st files; developers only call {@link #render}.</li>
 *   <li><b>Which</b>: Spring AI {@code PromptTemplate} uses {name} placeholders.</li>
 *   <li><b>How</b>: read file -> substitute variables -> pass to ChatClient.</li>
 * </ul>
 */
@Component
public class PromptTemplates {
    private static final Logger log = LoggerFactory.getLogger(PromptTemplates.class);


    public String render(String templateName, Map<String, Object> variables) {
        try {
            String raw = new ClassPathResource("prompts/" + templateName + ".st").getContentAsString(StandardCharsets.UTF_8);
            log.debug("render template \"{}\" with variables {}", templateName, variables.keySet());
            return new PromptTemplate(raw).render(variables);
        } catch (IOException e) {
            throw new IllegalArgumentException("Unknown prompt template: " + templateName, e);
        }
    }
}
