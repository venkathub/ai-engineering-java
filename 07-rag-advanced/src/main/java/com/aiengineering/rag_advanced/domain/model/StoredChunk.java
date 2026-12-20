package com.aiengineering.rag_advanced.domain.model;

/**
 * A chunk as it is kept in the store.
 *
 * @param tenant  who owns it: every search is limited to one tenant
 * @param text    what was embedded and is searched
 * @param context what goes into the prompt when this chunk is retrieved (see {@link Piece})
 */
public record StoredChunk(String id, String tenant, String source, int index, String section, String text, String context) {}
