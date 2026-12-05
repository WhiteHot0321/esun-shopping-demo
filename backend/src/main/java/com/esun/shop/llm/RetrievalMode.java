package com.esun.shop.llm;

import java.util.Locale;

/** Which retriever answers {@code /api/support/ask}; configured by {@code llm.rag.mode} (task 090 R1). */
public enum RetrievalMode {
    HYBRID, VECTOR, BM25;

    public static RetrievalMode parse(String value) {
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new IllegalArgumentException("llm.rag.mode must be hybrid, vector or bm25 but was: " + value, ex);
        }
    }
}
