package com.esun.shop.llm;

import com.esun.shop.repository.DocEmbeddingRepository;
import com.esun.shop.repository.DocEmbeddingRepository.IndexedState;
import com.esun.shop.repository.FaqRepository;
import com.esun.shop.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * On startup, embeds every product row, FAQ row and policy chunk ({@link PolicyCorpus}) that is missing from
 * {@code doc_embedding}, whose text changed, whose source row was updated since it was last embedded, or that was
 * embedded by a different model than the one configured now (task 090 R1). Policy chunks that no longer exist are
 * deleted. Finally {@link RetrievalService} reloads the table into memory. Runs after all beans are constructed so it
 * always sees the fully wired repositories and LLM client. Per-doc embed+upsert work is delegated to
 * {@link EmbeddingIndexService}, the same path product writes use for incremental re-indexing.
 */
@Component
@ConditionalOnProperty(name = "llm.indexing.enabled", havingValue = "true", matchIfMissing = true)
public class EmbeddingIndexRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(EmbeddingIndexRunner.class);

    private final ProductRepository productRepository;
    private final FaqRepository faqRepository;
    private final PolicyCorpus policyCorpus;
    private final DocEmbeddingRepository docEmbeddingRepository;
    private final EmbeddingIndexService embeddingIndexService;
    private final RetrievalService retrievalService;
    private final LlmClient llmClient;
    private volatile boolean startupPassFinished;

    public EmbeddingIndexRunner(ProductRepository productRepository,
                                 FaqRepository faqRepository,
                                 PolicyCorpus policyCorpus,
                                 DocEmbeddingRepository docEmbeddingRepository,
                                 EmbeddingIndexService embeddingIndexService,
                                 RetrievalService retrievalService,
                                 LlmClient llmClient) {
        this.productRepository = productRepository;
        this.faqRepository = faqRepository;
        this.policyCorpus = policyCorpus;
        this.docEmbeddingRepository = docEmbeddingRepository;
        this.embeddingIndexService = embeddingIndexService;
        this.retrievalService = retrievalService;
        this.llmClient = llmClient;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (llmClient.isDisabled()) {
            // startupPassFinished stays false, which also keeps retryUntilReady() idle.
            log.info("AI 客服未啟用（llm.provider=none），不建立 embedding 索引");
            return;
        }
        try {
            indexAll();
        } finally {
            startupPassFinished = true;
        }
    }

    /**
     * Repairs a startup pass that left nothing to answer from (model or database not up yet, model not pulled yet);
     * without it the assistant would stay unavailable until the next restart. Does nothing once the index is usable.
     * The single probe call keeps a dead model from costing one timeout per document on the shared scheduler thread.
     */
    @Scheduled(initialDelayString = "${llm.indexing.retry-interval-ms:60000}",
            fixedDelayString = "${llm.indexing.retry-interval-ms:60000}")
    public void retryUntilReady() {
        if (!startupPassFinished || retrievalService.isReady()) {
            return;
        }
        try {
            llmClient.embed("ping");
        } catch (LlmException | UnsupportedOperationException ex) {
            log.warn("AI 客服索引尚未建立，embedding 模型仍無法使用，稍後重試：{}", ex.getMessage());
            return;
        }
        indexAll();
    }

    private void indexAll() {
        List<IndexableDoc> docs = new ArrayList<>();
        Map<String, Map<String, IndexedState>> indexed = new HashMap<>();
        List<String> policyIds = new ArrayList<>();
        int removedPolicies;
        try {
            docs.addAll(productRepository.findAllForIndexing());
            docs.addAll(faqRepository.findAllForIndexing());
            for (PolicyCorpus.PolicyChunk chunk : policyCorpus.chunks()) {
                docs.add(new IndexableDoc(PolicyCorpus.SOURCE_TYPE, chunk.sourceId(), chunk.content(), null));
                policyIds.add(chunk.sourceId());
            }
            for (String sourceType : Set.of("product", "faq", PolicyCorpus.SOURCE_TYPE)) {
                indexed.put(sourceType, docEmbeddingRepository.findIndexState(sourceType));
            }
            removedPolicies = docEmbeddingRepository.deleteAllExcept(PolicyCorpus.SOURCE_TYPE, policyIds);
        } catch (DataAccessException ex) {
            log.warn("略過 embedding 索引：資料庫目前無法使用；稍後重試，完成前 AI 客服會回覆暫時無法使用", ex);
            return;
        }

        String model = llmClient.embedModel();
        int embedded = 0;
        for (IndexableDoc doc : docs) {
            IndexedState existing = indexed.get(doc.sourceType()).get(doc.sourceId());
            if (needsEmbedding(doc, existing, model) && embeddingIndexService.indexDoc(doc)) {
                embedded++;
            }
        }

        log.info("Embedding 索引完成（模型 {}），本次新增/更新 {} 筆，移除已不存在的政策段落 {} 筆", model, embedded, removedPolicies);
        try {
            retrievalService.reload();
            retrievalService.markStartupIndexingDone();
        } catch (DataAccessException ex) {
            log.warn("embedding 已處理，但無法從資料庫重新載入檢索快取；稍後重試", ex);
        }
    }

    /**
     * A doc must be (re-)embedded when it was never indexed, was indexed by another (or an unknown) model, its text
     * changed, or its source row was updated after it was indexed.
     */
    static boolean needsEmbedding(IndexableDoc doc, IndexedState existing, String model) {
        if (existing == null) {
            return true;
        }
        if (model == null || !model.equals(existing.embedModel())) {
            return true;
        }
        if (!doc.content().equals(existing.content())) {
            return true;
        }
        return doc.updatedAt() != null && existing.updatedAt().isBefore(doc.updatedAt());
    }
}
