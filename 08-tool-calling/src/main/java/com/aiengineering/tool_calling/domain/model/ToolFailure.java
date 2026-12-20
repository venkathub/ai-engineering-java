package com.aiengineering.tool_calling.domain.model;

/**
 * A tool could not do what was asked, for a reason the model may be told: no such order, wrong status, the carrier did not answer.
 * The message is written for the model. Any other exception from a tool is a bug and is not shown to the model.
 */
public class ToolFailure extends RuntimeException {
    public ToolFailure(String message) {
        super(message);
    }
}
