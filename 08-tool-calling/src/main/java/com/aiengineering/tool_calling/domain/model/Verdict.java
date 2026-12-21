package com.aiengineering.tool_calling.domain.model;

/** A policy decision with the rule that produced it, in words a person can read in the audit trail. */
public record Verdict(Decision decision, String reason) {}
