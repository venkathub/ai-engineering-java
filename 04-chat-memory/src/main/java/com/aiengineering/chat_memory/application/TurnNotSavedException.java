package com.aiengineering.chat_memory.application;

/**
 * The model answered, but the turn could not be written to the store. Different from a failed model call: the caller has (or had) the answer,
 * and the next turn will not remember it. The message is fixed text, so the database's error (SQL, table names) never reaches the caller;
 * the cause is logged on the server with its stack trace.
 */
public class TurnNotSavedException extends IllegalStateException {
    public static final String MESSAGE = "The answer was complete but the turn could not be saved, so the next turn will not remember it.";

    public TurnNotSavedException(Throwable cause) {
        super(MESSAGE, cause);
    }
}
