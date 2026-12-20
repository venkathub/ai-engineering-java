package com.aiengineering.rag_advanced.domain.model;

/** The same question answered twice: {@code basic} with plain vector search, {@code advanced} with the switches of the request. */
public record Comparison(String question, Answer basic, Answer advanced) {}
