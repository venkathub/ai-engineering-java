package com.aiengineering.tool_calling.domain.model;

/** One line of the audit trail: who asked for what, what was decided and what happened. {@code via} says how the request arrived. */
public record AuditEntry(long number, String at, String customer, String via, String tool, String arguments, String decision, String outcome, String detail) {}
