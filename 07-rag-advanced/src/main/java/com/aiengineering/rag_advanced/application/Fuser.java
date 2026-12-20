package com.aiengineering.rag_advanced.application;

import com.aiengineering.rag_advanced.domain.rule.Fusion;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Retrieval step "fuse": several ranked lists (vector and keyword, one pair per searched wording) become one. The rule is
 * {@link Fusion}; this bean exists so the step is a line of its own in the API journal. It calls no model.
 */
@Component
public class Fuser {
    /** Chunk ids with their points, best first. */
    public Map<String, Double> fuse(List<List<String>> rankedIds) {
        return Fusion.reciprocalRank(rankedIds);
    }
}
