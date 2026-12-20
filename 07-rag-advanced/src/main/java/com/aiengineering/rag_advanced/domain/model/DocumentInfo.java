package com.aiengineering.rag_advanced.domain.model;

/** One stored document: the chunks that share a tenant and a source name. */
public record DocumentInfo(String tenant, String source, int chunks, int characters) {}
