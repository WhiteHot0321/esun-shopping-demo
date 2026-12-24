package com.esun.shop.llm;

import com.esun.shop.model.DocEmbedding;
import com.esun.shop.repository.DocEmbeddingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Retrieval for the support assistant (task 090 R1). Keeps every {@code doc_embedding} row in memory and answers a
 * question with one of three modes ({@code llm.rag.mode}). The task 090 evaluation chose {@code vector} as the default:
 * on the sample corpus even the best tuned hybrid matched its recall@4 but not its MRR.
 * <ul>
 *   <li>{@code vector} (default) - cosine similarity between the question's embedding and each row's embedding;</li>
 *   <li>{@code bm25} - keyword scoring over the rows' text ({@link Bm25Index}, CJK bigrams);</li>
 *   <li>{@code hybrid} - the top results of each, fused with {@link ReciprocalRankFusion}; candidate
 *       depth, RRF k and the BM25 weight come from {@link HybridSettings} ({@code llm.rag.hybrid.*}).</li>
 * </ul>
 *
 * <p>Embedding-model guard: a vector is only comparable with vectors from the same model. Rows whose
 * {@code embed_model} differs from the configured model (or is unknown) are left out of vector search until the
 * indexer re-embeds them, and a vector whose dimension differs from the question's is never compared - the previous
 * implementation silently compared the first {@code min(a, b)} components of mismatched vectors. Those rows still take
 * part in BM25, which only needs their text.
 *
 * <p>The snapshot is replaced atomically on {@link #reload()}, which {@link EmbeddingIndexRunner} and
 * {@link EmbeddingIndexService} call after writing embeddings.
 *
 * <p>With indexing enabled, a search fails with {@link KnowledgeIndexNotReadyException} until the startup indexing pass
 * has finished and stored something. Answering from an empty or partial index would make the assistant claim that
 * existing products and policies do not exist.
 */
@Service
public class RetrievalService {
    private static final Logger log = LoggerFactory.getLogger(RetrievalService.class);

    private final DocEmbeddingRepository docEmbeddingRepository;
    private final LlmClient llmClient;
    private final RetrievalMode defaultMode;
    private final HybridSettings hybridSettings;
    private final boolean indexingEnabled;
    private volatile boolean startupIndexingDone;
    private final AtomicReference<Snapshot> snapshot = new AtomicReference<>(Snapshot.EMPTY);

    @Autowired
    public RetrievalService(DocEmbeddingRepository docEmbeddingRepository, LlmClient llmClient,
                            @Value("${llm.rag.mode:vector}") String mode,
                            @Value("${llm.rag.hybrid.candidates:5}") int candidates,
                            @Value("${llm.rag.hybrid.rrf-k:60}") int rrfK,
                            @Value("${llm.rag.hybrid.bm25-weight:0.5}") double bm25Weight,
                            @Value("${llm.indexing.enabled:true}") String indexingEnabled) {
        // Same rule as the @ConditionalOnProperty of EmbeddingIndexRunner: only "true" creates the runner.
        this(docEmbeddingRepository, llmClient, mode, new HybridSettings(candidates, rrfK, bm25Weight),
                "true".equalsIgnoreCase(indexingEnabled));
    }

    RetrievalService(DocEmbeddingRepository docEmbeddingRepository, LlmClient llmClient, String mode,
                     HybridSettings hybridSettings) {
        this(docEmbeddingRepository, llmClient, mode, hybridSettings, false);
    }

    RetrievalService(DocEmbeddingRepository docEmbeddingRepository, LlmClient llmClient, String mode,
                     HybridSettings hybridSettings, boolean indexingEnabled) {
        this.docEmbeddingRepository = docEmbeddingRepository;
        this.llmClient = llmClient;
        this.defaultMode = RetrievalMode.parse(mode);
        this.hybridSettings = hybridSettings;
        this.indexingEnabled = indexingEnabled;
    }

    public HybridSettings hybridSettings() {
        return hybridSettings;
    }

    public RetrievalMode defaultMode() {
        return defaultMode;
    }

    public void reload() {
        String model = llmClient.embedModel();
        List<CachedDoc> docs = new ArrayList<>();
        int otherModel = 0;
        for (DocEmbedding row : docEmbeddingRepository.findAll()) {
            boolean sameModel = model != null && model.equals(row.getEmbedModel());
            if (!sameModel) {
                otherModel++;
            }
            docs.add(new CachedDoc(row.getSourceType(), row.getSourceId(), row.getContent(),
                    sameModel ? row.getEmbedding() : null));
        }
        snapshot.set(new Snapshot(List.copyOf(docs)));
        if (otherModel > 0) {
            log.warn("{} 筆 embedding 不是由目前的模型 {} 產生，暫時只參與關鍵字檢索，待重新索引", otherModel, model);
        }
    }

    /** Called by {@link EmbeddingIndexRunner} once a full indexing pass is stored and reloaded. */
    void markStartupIndexingDone() {
        startupIndexingDone = true;
    }

    boolean isReady() {
        return isReady(snapshot.get());
    }

    private boolean isReady(Snapshot current) {
        return !indexingEnabled || (startupIndexingDone && !current.docs().isEmpty());
    }

    public List<SearchResult> search(String query, int topK) {
        return search(query, topK, defaultMode);
    }

    public List<SearchResult> search(String query, int topK, RetrievalMode mode) {
        return search(query, topK, mode, hybridSettings);
    }

    /** Like {@link #search(String, int, RetrievalMode)} with explicit hybrid settings; used by the offline evaluation. */
    public List<SearchResult> search(String query, int topK, RetrievalMode mode, HybridSettings settings) {
        Snapshot current = snapshot.get();
        if (!isReady(current)) {
            throw new KnowledgeIndexNotReadyException();
        }
        return switch (mode) {
            case VECTOR -> vectorSearch(current, query, topK);
            case BM25 -> keywordSearch(current, query, topK);
            case HYBRID -> hybridSearch(current, query, topK, settings);
        };
    }

    private List<SearchResult> hybridSearch(Snapshot current, String query, int topK, HybridSettings settings) {
        List<SearchResult> vector = vectorSearch(current, query, settings.candidates());
        List<SearchResult> keyword = keywordSearch(current, query, settings.candidates());
        Map<String, SearchResult> byKey = new HashMap<>();
        for (SearchResult result : keyword) {
            byKey.putIfAbsent(key(result), result);
        }
        for (SearchResult result : vector) {
            byKey.putIfAbsent(key(result), result);
        }
        return ReciprocalRankFusion.fuse(List.of(
                        vector.stream().map(RetrievalService::key).toList(),
                        keyword.stream().map(RetrievalService::key).toList()),
                        List.of(1.0, settings.bm25Weight()), settings.rrfK())
                .stream()
                .limit(topK)
                .map(fused -> byKey.get(fused.key()).withScore(fused.score()))
                .toList();
    }

    private List<SearchResult> vectorSearch(Snapshot current, String query, int limit) {
        float[] queryEmbedding = llmClient.embed(query);
        List<SearchResult> results = new ArrayList<>();
        int wrongDimension = 0;
        for (CachedDoc doc : current.docs()) {
            if (doc.embedding() == null) {
                continue;
            }
            if (doc.embedding().length != queryEmbedding.length) {
                wrongDimension++;
                continue;
            }
            results.add(doc.toResult(cosineSimilarity(queryEmbedding, doc.embedding())));
        }
        if (wrongDimension > 0) {
            log.warn("{} 筆 embedding 的維度與查詢向量（{} 維）不同，已排除於向量檢索", wrongDimension, queryEmbedding.length);
        }
        results.sort(Comparator.comparingDouble(SearchResult::score).reversed());
        return results.size() > limit ? List.copyOf(results.subList(0, limit)) : results;
    }

    private List<SearchResult> keywordSearch(Snapshot current, String query, int limit) {
        return current.bm25().search(query, limit).stream()
                .map(hit -> current.docs().get(hit.docIndex()).toResult(hit.score()))
                .toList();
    }

    /**
     * Cosine similarity of two vectors of the same model. Vectors of different dimensions come from different models
     * and have no meaningful similarity, so they are rejected instead of being truncated to the shorter one.
     */
    static double cosineSimilarity(float[] a, float[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException(
                    "Cannot compare embeddings of different dimensions: " + a.length + " vs " + b.length);
        }
        double dot = 0;
        double normA = 0;
        double normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA == 0 || normB == 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private static String key(SearchResult result) {
        return result.sourceType() + ":" + result.sourceId();
    }

    /** {@code embedding} is null when the row was produced by another model (excluded from vector search). */
    private record CachedDoc(String sourceType, String sourceId, String content, float[] embedding) {
        SearchResult toResult(double score) {
            return new SearchResult(sourceType, sourceId, content, score);
        }
    }

    private record Snapshot(List<CachedDoc> docs, Bm25Index bm25) {
        static final Snapshot EMPTY = new Snapshot(List.of());

        Snapshot(List<CachedDoc> docs) {
            this(docs, new Bm25Index(docs.stream().map(CachedDoc::content).toList()));
        }
    }
}
