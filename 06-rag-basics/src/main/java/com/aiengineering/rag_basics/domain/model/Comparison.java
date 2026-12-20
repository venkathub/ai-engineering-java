package com.aiengineering.rag_basics.domain.model;

/** The same question answered twice: from the model's own knowledge, and from the retrieved chunks. */
public record Comparison(String question, PlainAnswer withoutRag, Answer withRag) {}
