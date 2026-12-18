package com.aiengineering.guardrails;

/** Typed failure so a controller advice can map it to HTTP 422 and write an audit event. */
public class GuardrailViolationException extends RuntimeException {
    public GuardrailViolationException(String message) { super(message); }
}
