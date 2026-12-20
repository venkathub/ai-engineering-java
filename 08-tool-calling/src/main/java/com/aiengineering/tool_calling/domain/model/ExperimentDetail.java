package com.aiengineering.tool_calling.domain.model;

import java.util.Map;

/** One question of the experiment: the tool a person would pick, and per description style what the model picked and whether its arguments were valid. */
public record ExperimentDetail(String question, String expected, Map<String, String> picked, Map<String, String> arguments, Map<String, Boolean> valid) {}
