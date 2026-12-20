package com.aiengineering.embeddings.domain.model;

import java.util.List;

public record DimensionReport(String query, String model, int fullDimensions, List<DimensionRow> rows) {}
