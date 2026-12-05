package com.esun.shop.llm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion (Cormack et al., 2009): score(d) = Σ w_i / (k + rank_i(d)), ranks starting at 1, w_i = 1 in
 * the classic form. It uses only positions, so BM25 scores (unbounded) and cosine similarities (-1..1) can be combined
 * without normalizing either. A document found by several retrievers beats one found by only one of them at a similar
 * rank; a weight below 1 lets one retriever count for less.
 */
public final class ReciprocalRankFusion {
    public static final int DEFAULT_K = 60;

    private ReciprocalRankFusion() {
    }

    public static <K> List<Fused<K>> fuse(List<List<K>> rankings, int k) {
        return fuse(rankings, Collections.nCopies(rankings.size(), 1.0), k);
    }

    /**
     * Fuses ranked lists of keys, list {@code i} weighted by {@code weights.get(i)}. Ties are broken by the best single
     * rank, then by first appearance (earlier lists first), so the result is deterministic.
     */
    public static <K> List<Fused<K>> fuse(List<List<K>> rankings, List<Double> weights, int k) {
        if (weights.size() != rankings.size()) {
            throw new IllegalArgumentException("One weight per ranking is required");
        }
        Map<K, double[]> state = new LinkedHashMap<>(); // [score, bestRank]
        for (int list = 0; list < rankings.size(); list++) {
            List<K> ranking = rankings.get(list);
            double weight = weights.get(list);
            for (int i = 0; i < ranking.size(); i++) {
                int rank = i + 1;
                double[] entry = state.computeIfAbsent(ranking.get(i), key -> new double[]{0, Double.MAX_VALUE});
                entry[0] += weight / (k + rank);
                entry[1] = Math.min(entry[1], rank);
            }
        }
        List<Fused<K>> fused = new ArrayList<>(state.size());
        state.forEach((key, entry) -> fused.add(new Fused<>(key, entry[0], (int) entry[1])));
        // List.sort is stable, so equal (score, bestRank) keep insertion order.
        fused.sort(Comparator.<Fused<K>>comparingDouble(Fused::score).reversed().thenComparingInt(Fused::bestRank));
        return fused;
    }

    public record Fused<K>(K key, double score, int bestRank) {
    }
}
