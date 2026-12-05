package com.esun.shop.llm;

/**
 * One retrieved document. {@code score} depends on the retrieval mode: cosine similarity (vector), BM25 score (bm25)
 * or reciprocal-rank-fusion score (hybrid). It orders results within one answer; it is not comparable across modes.
 */
public record SearchResult(String sourceType, String sourceId, String content, double score) {
    SearchResult withScore(double newScore) {
        return new SearchResult(sourceType, sourceId, content, newScore);
    }
}
