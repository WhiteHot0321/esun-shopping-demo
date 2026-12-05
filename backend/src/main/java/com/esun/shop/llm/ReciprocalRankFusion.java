package com.esun.shop.llm;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion (Cormack et al., 2009): score(d) = Σ 1 / (k + rank_i(d)), ranks starting at 1. It uses only
 * positions, so BM25 scores (unbounded) and cosine similarities (-1..1) can be combined without normalizing either.
 * A document found by both retrievers beats one found by only one of them at a similar rank.
 */
public final class ReciprocalRankFusion {
    public static final int DEFAULT_K = 60;

    private ReciprocalRankFusion() {
    }

    /**
     * Fuses ranked lists of keys. Ties are broken by the best single rank, then by first appearance (earlier lists
     * first), so the result is deterministic.
     */
    public static <K> List<Fused<K>> fuse(List<List<K>> rankings, int k) {
        Map<K, double[]> state = new LinkedHashMap<>(); // [score, bestRank]
        for (List<K> ranking : rankings) {
            for (int i = 0; i < ranking.size(); i++) {
                int rank = i + 1;
                double[] entry = state.computeIfAbsent(ranking.get(i), key -> new double[]{0, Double.MAX_VALUE});
                entry[0] += 1.0 / (k + rank);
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
