package com.aiengineering.tool_calling.domain.model;

import java.util.List;

public record Experiment(String customer, int modelCalls, long millis, List<ExperimentRow> rows, List<ExperimentDetail> details, String note) {}
