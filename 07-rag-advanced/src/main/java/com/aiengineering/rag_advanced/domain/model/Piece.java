package com.aiengineering.rag_advanced.domain.model;

/**
 * One piece of a document after chunking.
 *
 * @param index   its place in the document, from 1
 * @param section the heading it stands under; empty when the strategy does not look at headings
 * @param text    what is embedded and searched
 * @param context what the model is given when this piece is retrieved: the same as {@code text}, except for parent-child chunking,
 *                where it is the whole section the piece was cut from
 */
public record Piece(int index, String section, String text, String context) {}
