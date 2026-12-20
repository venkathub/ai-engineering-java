/**
 * <b>Domain</b>: what retrieval-augmented generation is, in plain Java. {@code model} holds the values, {@code port} what this module
 * needs from outside (a vector store, a chat model, a file reader), {@code rule} the decisions: how to chunk, which chunks are relevant,
 * how the prompt is built, how citations are checked. Imports no Spring and no other layer.
 */
package com.aiengineering.rag_basics.domain;
