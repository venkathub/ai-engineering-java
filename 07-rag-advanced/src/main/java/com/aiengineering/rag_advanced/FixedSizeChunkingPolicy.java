package com.aiengineering.rag_advanced;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * STARTER chunker: fixed word windows with overlap. Deliberately naive so you can beat it.
 *
 * <ul>
 *   <li><b>What</b>: windows of {@code size} words, each starting {@code size - overlap} words after the previous.</li>
 *   <li><b>Why</b>: overlap keeps sentences that straddle a boundary retrievable.</li>
 *   <li><b>Which</b>: it ignores headings and sentences, so it can cut mid-thought. TODO(learner): write a paragraph/heading-aware policy and compare with module 13 metrics.</li>
 * </ul>
 */
@Component
public class FixedSizeChunkingPolicy implements ChunkingPolicy {
    private static final Logger log = LoggerFactory.getLogger(FixedSizeChunkingPolicy.class);


    private static final int SIZE = 120;
    private static final int OVERLAP = 20;

    @Override
    public List<String> split(String text) {
        return split(text, SIZE, OVERLAP);
    }

    public List<String> split(String text, int size, int overlap) {
        if (size <= 0 || overlap < 0 || overlap >= size) throw new IllegalArgumentException("need 0 <= overlap < size");
        String[] words = text.trim().split("\\s+");
        log.debug("chunking {} words with size={} overlap={} (step={})", words.length, size, overlap, size - overlap);
        List<String> chunks = new ArrayList<>();
        for (int start = 0; start < words.length; start += size - overlap) {
            int end = Math.min(words.length, start + size);
            chunks.add(String.join(" ", java.util.Arrays.copyOfRange(words, start, end)));
            if (end == words.length) break;
        }
        return chunks;
    }
}
