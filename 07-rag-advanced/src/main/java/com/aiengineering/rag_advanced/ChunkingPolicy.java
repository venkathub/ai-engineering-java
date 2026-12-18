package com.aiengineering.rag_advanced;

import java.util.List;

/**
 * How documents are cut into chunks.
 *
 * <ul>
 *   <li><b>What</b>: strategy that turns one long text into retrievable pieces.</li>
 *   <li><b>Why</b>: too big = noisy and costly; too small = loses context. This is the #1 RAG quality lever.</li>
 *   <li><b>When</b>: at ingestion; changing it requires re-ingesting everything.</li>
 *   <li><b>Where</b>: ingestion pipeline.</li>
 *   <li><b>Who</b>: AI engineer decides, validated by evaluation (module 13).</li>
 *   <li><b>Which</b>: fixed-size with overlap | sentence/paragraph aware | heading/structure aware | parent-child.</li>
 *   <li><b>How</b>: implement {@link #split}. {@link FixedSizeChunkingPolicy} is the starter; replace it with YOUR design.</li>
 * </ul>
 */
public interface ChunkingPolicy {
    List<String> split(String documentText);
}
