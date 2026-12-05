package com.esun.shop.llm;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Immutable Okapi BM25 index over a small in-memory corpus (task 090 R1). Built once per cache reload, so it never
 * sees concurrent writes. Uses the non-negative IDF variant {@code ln(1 + (N - df + 0.5) / (df + 0.5))}: with the
 * classic form a term found in more than half of the documents would get a negative weight and push matching
 * documents below non-matching ones, which is wrong for a tiny corpus like ours.
 */
public final class Bm25Index {
    public static final double DEFAULT_K1 = 1.2;
    public static final double DEFAULT_B = 0.75;

    private final double k1;
    private final double b;
    private final List<Map<String, Integer>> termFrequencies = new ArrayList<>();
    private final int[] lengths;
    private final Map<String, Integer> documentFrequency = new HashMap<>();
    private final double averageLength;

    public Bm25Index(List<String> documents) {
        this(documents, DEFAULT_K1, DEFAULT_B);
    }

    public Bm25Index(List<String> documents, double k1, double b) {
        this.k1 = k1;
        this.b = b;
        this.lengths = new int[documents.size()];
        long totalLength = 0;
        for (int i = 0; i < documents.size(); i++) {
            List<String> tokens = TextTokenizer.tokenize(documents.get(i));
            Map<String, Integer> tf = new HashMap<>();
            for (String token : tokens) {
                tf.merge(token, 1, Integer::sum);
            }
            for (String term : tf.keySet()) {
                documentFrequency.merge(term, 1, Integer::sum);
            }
            termFrequencies.add(tf);
            lengths[i] = tokens.size();
            totalLength += tokens.size();
        }
        this.averageLength = documents.isEmpty() ? 0 : (double) totalLength / documents.size();
    }

    public int size() {
        return lengths.length;
    }

    /**
     * Returns up to {@code limit} documents with a positive score, best first. Each distinct query term counts once.
     * Ties keep corpus order so results are deterministic.
     */
    public List<Hit> search(String query, int limit) {
        List<Hit> hits = new ArrayList<>();
        if (limit <= 0 || lengths.length == 0) {
            return hits;
        }
        LinkedHashSet<String> terms = new LinkedHashSet<>(TextTokenizer.tokenize(query));
        for (int doc = 0; doc < lengths.length; doc++) {
            double score = score(terms, doc);
            if (score > 0) {
                hits.add(new Hit(doc, score));
            }
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed().thenComparingInt(Hit::docIndex));
        return hits.size() > limit ? new ArrayList<>(hits.subList(0, limit)) : hits;
    }

    private double score(Iterable<String> terms, int doc) {
        Map<String, Integer> tf = termFrequencies.get(doc);
        double lengthNorm = averageLength == 0 ? 1 : lengths[doc] / averageLength;
        double score = 0;
        for (String term : terms) {
            Integer frequency = tf.get(term);
            if (frequency == null) {
                continue;
            }
            double idf = idf(term);
            score += idf * (frequency * (k1 + 1)) / (frequency + k1 * (1 - b + b * lengthNorm));
        }
        return score;
    }

    double idf(String term) {
        int df = documentFrequency.getOrDefault(term, 0);
        return Math.log(1 + (lengths.length - df + 0.5) / (df + 0.5));
    }

    /** A matching document, identified by its position in the list given to the constructor. */
    public record Hit(int docIndex, double score) {
    }
}
