package com.aiengineering.plainllm.json;

/** The model's text is not JSON that fits the requested type. The message is one short line (parsers can quote the whole reply, so it is cut). */
public class JsonReplyException extends RuntimeException {
    public JsonReplyException(String message) {
        super(message);
    }
}
