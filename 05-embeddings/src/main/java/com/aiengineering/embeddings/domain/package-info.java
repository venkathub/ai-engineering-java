/**
 * The pure core: {@code model} (records), {@code port} (what the core needs from outside: an embedder, a place to keep vectors) and
 * {@code rule} (the arithmetic: similarity measures, keyword overlap, nearest neighbours, grouping, input limits). No Spring, no I/O, so every
 * rule is tested with plain numbers.
 */
package com.aiengineering.embeddings.domain;
