package com.aiengineering.chat_memory.application;

/**
 * The model call succeeded but returned no text, so there is no answer to save. Its message is safe to show to the caller: it is written
 * here, not by the provider. A type of its own, so a streamed turn can tell it apart from a provider failure without reading message text.
 */
public class EmptyAnswerException extends IllegalStateException {
    public EmptyAnswerException(String message) {
        super(message);
    }
}
