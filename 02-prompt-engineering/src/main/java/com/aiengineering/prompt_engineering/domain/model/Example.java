package com.aiengineering.prompt_engineering.domain.model;

/** One few-shot example: an input and the answer we want the model to imitate. */
public record Example(String input, String label) {}
