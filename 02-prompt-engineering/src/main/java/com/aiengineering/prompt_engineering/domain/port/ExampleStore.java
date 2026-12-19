package com.aiengineering.prompt_engineering.domain.port;

import com.aiengineering.prompt_engineering.domain.model.Example;

import java.util.List;

/** Port: the few-shot examples of one task, kept in a file so domain experts can edit them without touching Java. */
public interface ExampleStore {
    List<Example> examples(String set);
}
