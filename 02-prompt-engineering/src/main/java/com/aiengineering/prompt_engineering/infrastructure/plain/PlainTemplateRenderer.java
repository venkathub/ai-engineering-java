package com.aiengineering.prompt_engineering.infrastructure.plain;

import com.aiengineering.plainllm.template.Templates;
import com.aiengineering.prompt_engineering.domain.port.TemplateRenderer;
import org.springframework.stereotype.Component;

import java.util.Map;

/** {name} placeholders filled by 25 lines of plain Java ({@code Templates.render}) instead of Spring AI's StringTemplate engine. */
@Component
public class PlainTemplateRenderer implements TemplateRenderer {
    @Override
    public String render(String template, Map<String, Object> variables) {
        return Templates.render(template, variables);
    }
}
