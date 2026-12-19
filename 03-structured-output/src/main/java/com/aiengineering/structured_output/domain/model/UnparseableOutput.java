package com.aiengineering.structured_output.domain.model;

/** The model replied, but not with JSON that fits the requested type. Not a network failure: retrying with feedback can fix it. */
public class UnparseableOutput extends RuntimeException {
    public UnparseableOutput(String message) {
        super(message);
    }
}
