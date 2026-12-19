package com.aiengineering.plainllm;

/** A failed call. {@code status} is the HTTP status, or 0 for a network problem. The message is already safe to show: key-like text is removed. */
public class LlmHttpException extends RuntimeException {
    private final int status;

    public LlmHttpException(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
