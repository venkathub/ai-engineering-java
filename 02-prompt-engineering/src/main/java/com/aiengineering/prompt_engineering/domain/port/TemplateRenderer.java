package com.aiengineering.prompt_engineering.domain.port;

import java.util.Map;

/** Port: fill the {placeholders} of a template with values. Free of cost: no model is involved. */
public interface TemplateRenderer {
    String render(String template, Map<String, Object> variables);
}
