package com.aiengineering.rag_basics.domain.port;

/** <b>Port</b>: turns an uploaded file (PDF, Word, plain text) into plain text. */
public interface TextExtractor {
    /** @throws IllegalArgumentException when the file cannot be read as a document */
    String extract(byte[] content, String filename);
}
