package com.aiengineering.rag_advanced.domain.model;

/**
 * One chunk and what every stage of the retrieval did with it. A field is null when that stage did not run or did not return this chunk.
 *
 * @param number       the passage number in the prompt, cited like [1]; 0 when the chunk was found but not used.
 *                     Two chunks cut from the same section share a number: the section is sent once
 * @param vectorRank   best place in a vector search (1 = closest), over all searched wordings
 * @param vectorScore  the cosine similarity behind that place
 * @param keywordRank  best place in a keyword search
 * @param fusedRank    place after the lists were merged; null when there was only one list
 * @param rerankScore  0 to 10 from the model; null when reranking was off or failed
 */
public record Candidate(int number, String source, int index, String section, String text, String context, Integer vectorRank, Double vectorScore,
                        Integer keywordRank, Double keywordScore, Integer fusedRank, Double fusedScore, Integer rerankScore) {
    public boolean used() {
        return number > 0;
    }
}
