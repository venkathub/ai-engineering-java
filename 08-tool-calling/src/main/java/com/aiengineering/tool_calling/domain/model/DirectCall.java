package com.aiengineering.tool_calling.domain.model;

/** One tool request made by hand, without a model: the same checks, the same policy, the same tool. */
public record DirectCall(String customer, CallRecord call) {}
