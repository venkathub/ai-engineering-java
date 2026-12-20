/**
 * <b>Application</b>: the use cases. {@code IngestionService} is the write side (text in, chunks stored); {@code Retriever} finds chunks
 * for a question; {@code RagService} builds the prompt, asks the model and checks the answer. Uses the domain ports only: no Spring AI,
 * no HTTP types.
 */
package com.aiengineering.rag_basics.application;
