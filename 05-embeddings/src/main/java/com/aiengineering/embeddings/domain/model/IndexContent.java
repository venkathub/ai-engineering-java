package com.aiengineering.embeddings.domain.model;

import java.util.List;

public record IndexContent(IndexInfo info, List<String> texts) {}
