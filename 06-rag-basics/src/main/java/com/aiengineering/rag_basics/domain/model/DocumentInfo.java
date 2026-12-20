package com.aiengineering.rag_basics.domain.model;

/** One ingested document, as a list entry. {@code characters} is the total length of its stored chunks, so overlapping text is counted twice. */
public record DocumentInfo(String source, int chunks, int characters) {}
