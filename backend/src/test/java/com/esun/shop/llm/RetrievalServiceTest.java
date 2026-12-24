package com.esun.shop.llm;

import com.esun.shop.model.DocEmbedding;
import com.esun.shop.repository.DocEmbeddingRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link RetrievalService}: the embedding-model guard, the three retrieval modes and RRF fusion.
 * The repository and LLM client are mocked; vectors are tiny hand-made ones.
 */
@ExtendWith(MockitoExtension.class)
class RetrievalServiceTest {
    private static final String MODEL = "bge-m3";

    @Mock
    private DocEmbeddingRepository repository;

    @Mock
    private LlmClient llmClient;

    @Test
    void vectorSearchIgnoresRowsFromAnotherOrUnknownModel() {
        // The foreign rows point exactly at the query; if they were compared they would win.
        givenRows(
                row("faq", "1", "退款需要多久", new float[]{0.6f, 0.8f, 0}, MODEL),
                row("faq", "2", "舊模型的列", new float[]{1, 0, 0}, "nomic-embed-text"),
                row("faq", "3", "沒有記錄模型的舊列", new float[]{1, 0, 0}, null));
        RetrievalService service = service("vector");
        when(llmClient.embed(anyString())).thenReturn(new float[]{1, 0, 0});

        List<SearchResult> results = service.search("退款", 4);

        assertThat(results).extracting(SearchResult::sourceId).containsExactly("1");
        assertThat(results.get(0).score()).isCloseTo(0.6, within(1e-6));
    }

    @Test
    void vectorSearchSkipsRowsWhoseDimensionDiffersInsteadOfTruncating() {
        // Same model name but a 2-dim vector: the old min(a, b) code would have scored it 1.0.
        givenRows(
                row("faq", "1", "正確維度", new float[]{0, 1, 0}, MODEL),
                row("faq", "2", "維度不同", new float[]{1, 0}, MODEL));
        RetrievalService service = service("vector");
        when(llmClient.embed(anyString())).thenReturn(new float[]{1, 0, 0.1f});

        List<SearchResult> results = service.search("問題", 4);

        assertThat(results).extracting(SearchResult::sourceId).containsExactly("1");
    }

    @Test
    void cosineSimilarityRejectsDifferentDimensions() {
        assertThatThrownBy(() -> RetrievalService.cosineSimilarity(new float[768], new float[1024]))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("768 vs 1024");
        assertThat(RetrievalService.cosineSimilarity(new float[]{1, 0}, new float[]{1, 0})).isEqualTo(1.0);
        assertThat(RetrievalService.cosineSimilarity(new float[]{0, 0}, new float[]{1, 0})).isZero();
    }

    @Test
    void bm25ModeUsesTextOfEveryRowIncludingOtherModelsAndNeverEmbeds() {
        givenRows(
                row("policy", "returns-3", "退換貨政策｜退款時間 約 5-7 個工作天退款", new float[]{1, 0}, "nomic-embed-text"),
                row("policy", "shipping-1", "運送政策｜出貨時間 2-3 個工作天出貨", new float[]{0, 1}, MODEL));
        RetrievalService service = service("bm25");

        List<SearchResult> results = service.search("退款要多久", 4);

        assertThat(results).extracting(SearchResult::sourceId).first().isEqualTo("returns-3");
        verify(llmClient, never()).embed(anyString());
    }

    @Test
    void hybridFusesBothRetrieversWithReciprocalRankFusion() {
        givenRows(
                row("product", "P001", "按摩椅", new float[]{1, 0}, MODEL),        // vector #1, no keyword match
                row("faq", "1", "退款需要多久 退款", new float[]{0.7f, 0.7f}, MODEL), // vector #2, keyword #1
                row("faq", "2", "付款方式", new float[]{0, 1}, MODEL));             // vector #3, no keyword match
        RetrievalService service = service("hybrid");
        when(llmClient.embed(anyString())).thenReturn(new float[]{1, 0});

        List<SearchResult> results = service.search("退款", 2);

        assertThat(results).extracting(SearchResult::sourceId).containsExactly("1", "P001");
        assertThat(results.get(0).score()).isCloseTo(1.0 / 62 + 1.0 / 61, within(1e-12));
        assertThat(results.get(0).content()).isEqualTo("退款需要多久 退款");
        assertThat(results.get(1).score()).isCloseTo(1.0 / 61, within(1e-12));
    }

    @Test
    void hybridSettingsControlCandidateDepthAndBm25Weight() {
        givenRows(
                row("product", "P001", "按摩椅", new float[]{1, 0}, MODEL),        // vector #1, no keyword match
                row("faq", "1", "退款需要多久 退款", new float[]{0.7f, 0.7f}, MODEL), // vector #2, keyword #1
                row("faq", "2", "付款方式", new float[]{0, 1}, MODEL));             // vector #3, no keyword match
        RetrievalService service = service("hybrid");
        when(llmClient.embed(anyString())).thenReturn(new float[]{1, 0});

        // One candidate each: vector contributes only P001, BM25 only faq 1; equal weights tie and vector comes first.
        assertThat(service.search("退款", 2, RetrievalMode.HYBRID, new HybridSettings(1, 60, 1.0)))
                .extracting(SearchResult::sourceId).containsExactly("P001", "1");
        // Half-weight BM25 with k = 0: faq 1 gets 1/2 (vector #2) + 0.5/1 (BM25 #1) = 1.0, P001 gets 1/1 = 1.0;
        // the tie goes to the better single rank, which both have (1), then to the vector list.
        List<SearchResult> weighted = service.search("退款", 3, RetrievalMode.HYBRID, new HybridSettings(20, 0, 0.5));
        assertThat(weighted).extracting(SearchResult::sourceId).containsExactly("P001", "1", "2");
        assertThat(weighted.get(1).score()).isCloseTo(1.0, within(1e-12));
        // BM25 weight 0 reduces hybrid to the vector order.
        assertThat(service.search("退款", 3, RetrievalMode.HYBRID, new HybridSettings(20, 60, 0.0)))
                .extracting(SearchResult::sourceId).containsExactly("P001", "1", "2");
    }

    @Test
    void springConstructorBuildsSettingsAndRejectsInvalidOnes() {
        RetrievalService service = new RetrievalService(repository, llmClient, "hybrid", 10, 30, 0.5, "true");

        assertThat(service.hybridSettings()).isEqualTo(new HybridSettings(10, 30, 0.5));
        assertThatThrownBy(() -> new HybridSettings(0, 60, 1.0)).hasMessageContaining("candidates");
        assertThatThrownBy(() -> new HybridSettings(20, -1, 1.0)).hasMessageContaining("rrf-k");
        assertThatThrownBy(() -> new HybridSettings(20, 60, -0.1)).hasMessageContaining("bm25-weight");
        assertThatThrownBy(() -> new HybridSettings(20, 60, Double.NaN)).hasMessageContaining("bm25-weight");
    }

    @Test
    void explicitModeOverridesTheConfiguredDefault() {
        givenRows(row("faq", "1", "退款需要多久", new float[]{1, 0}, MODEL));
        RetrievalService service = service("hybrid");

        assertThat(service.defaultMode()).isEqualTo(RetrievalMode.HYBRID);
        assertThat(service.search("退款", 4, RetrievalMode.BM25)).hasSize(1);
        verify(llmClient, never()).embed(anyString());
    }

    @Test
    void searchBeforeAnyReloadReturnsNothing() {
        RetrievalService service = new RetrievalService(repository, llmClient, "bm25", HybridSettings.DESIGN_DEFAULT);

        assertThat(service.search("退款", 4)).isEmpty();
    }

    @Test
    void searchIsUnavailableUntilTheStartupIndexingPassIsDone() {
        givenRows(row("faq", "1", "退款需要多久", new float[]{1, 0}, MODEL));
        when(llmClient.embedModel()).thenReturn(MODEL);
        RetrievalService service = new RetrievalService(repository, llmClient, "bm25", HybridSettings.DESIGN_DEFAULT, true);

        assertThatThrownBy(() -> service.search("退款", 4)).isInstanceOf(KnowledgeIndexNotReadyException.class);
        // A product write reloads the snapshot while the startup pass is still running: the index is only partial.
        service.reload();
        assertThatThrownBy(() -> service.search("退款", 4)).isInstanceOf(KnowledgeIndexNotReadyException.class);

        service.markStartupIndexingDone();
        assertThat(service.search("退款", 4)).extracting(SearchResult::sourceId).containsExactly("1");
    }

    @Test
    void searchStaysUnavailableWhenTheStartupPassStoredNothing() {
        // The model was down during the first start, so every document was skipped.
        RetrievalService service = new RetrievalService(repository, llmClient, "bm25", HybridSettings.DESIGN_DEFAULT, true);
        service.markStartupIndexingDone();

        assertThatThrownBy(() -> service.search("退款", 4)).isInstanceOf(KnowledgeIndexNotReadyException.class);
    }

    @Test
    void invalidModeFailsFast() {
        assertThatThrownBy(() -> new RetrievalService(repository, llmClient, "semantic", HybridSettings.DESIGN_DEFAULT))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("hybrid, vector or bm25");
        assertThat(RetrievalMode.parse(" Vector ")).isEqualTo(RetrievalMode.VECTOR);
    }

    private RetrievalService service(String mode) {
        when(llmClient.embedModel()).thenReturn(MODEL);
        RetrievalService service = new RetrievalService(repository, llmClient, mode, HybridSettings.DESIGN_DEFAULT);
        service.reload();
        return service;
    }

    private void givenRows(DocEmbedding... rows) {
        when(repository.findAll()).thenReturn(List.of(rows));
    }

    private static DocEmbedding row(String type, String id, String content, float[] embedding, String model) {
        DocEmbedding doc = new DocEmbedding();
        doc.setSourceType(type);
        doc.setSourceId(id);
        doc.setContent(content);
        doc.setEmbedding(embedding);
        doc.setEmbedModel(model);
        return doc;
    }
}
