package com.esun.shop.llm;

/**
 * The knobs of hybrid retrieval (task 090 R1), configured under {@code llm.rag.hybrid}:
 * <ul>
 *   <li>{@code candidates} - how many results each retriever contributes to the fusion;</li>
 *   <li>{@code rrfK} - the RRF constant k in 1 / (k + rank); smaller k favours top ranks more;</li>
 *   <li>{@code bm25Weight} - the BM25 list's weight in the fusion (the vector list has weight 1).</li>
 * </ul>
 */
public record HybridSettings(int candidates, int rrfK, double bm25Weight) {
    /** The settings in the original task 090 design (top 20 each, k 60, equal weights). */
    public static final HybridSettings DESIGN_DEFAULT = new HybridSettings(20, ReciprocalRankFusion.DEFAULT_K, 1.0);

    public HybridSettings {
        if (candidates < 1) {
            throw new IllegalArgumentException("llm.rag.hybrid.candidates must be at least 1 but was " + candidates);
        }
        if (rrfK < 0) {
            throw new IllegalArgumentException("llm.rag.hybrid.rrf-k must not be negative but was " + rrfK);
        }
        if (!(bm25Weight >= 0) || Double.isInfinite(bm25Weight)) {
            throw new IllegalArgumentException("llm.rag.hybrid.bm25-weight must be a finite number >= 0 but was " + bm25Weight);
        }
    }

    @Override
    public String toString() {
        return "candidates=" + candidates + ", k=" + rrfK + ", bm25Weight=" + bm25Weight;
    }
}
