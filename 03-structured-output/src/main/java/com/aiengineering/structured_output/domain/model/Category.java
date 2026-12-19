package com.aiengineering.structured_output.domain.model;

/** A closed set the model must choose from. An enum in the schema is the strongest hint, and an unknown value fails parsing. */
public enum Category { BILLING, TECHNICAL, ACCOUNT, OTHER }
