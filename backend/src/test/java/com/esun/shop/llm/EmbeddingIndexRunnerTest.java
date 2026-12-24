package com.esun.shop.llm;

import com.esun.shop.repository.DocEmbeddingRepository;
import com.esun.shop.repository.DocEmbeddingRepository.IndexedState;
import com.esun.shop.repository.FaqRepository;
import com.esun.shop.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The re-embedding rule of {@link EmbeddingIndexRunner#needsEmbedding}, including the embedding-model guard, and when
 * the runner declares the index ready to answer from.
 */
class EmbeddingIndexRunnerTest {
    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 5, 9, 0);

    @Test
    void missingRowIsEmbedded() {
        assertThat(EmbeddingIndexRunner.needsEmbedding(doc("內容", T0), null, "bge-m3")).isTrue();
    }

    @Test
    void upToDateRowFromTheSameModelIsSkipped() {
        assertThat(EmbeddingIndexRunner.needsEmbedding(doc("內容", T0), new IndexedState("內容", "bge-m3", T0), "bge-m3"))
                .isFalse();
    }

    @Test
    void rowFromAnotherOrUnknownModelIsReEmbedded() {
        assertThat(EmbeddingIndexRunner.needsEmbedding(doc("內容", T0),
                new IndexedState("內容", "nomic-embed-text", T0), "bge-m3")).isTrue();
        assertThat(EmbeddingIndexRunner.needsEmbedding(doc("內容", T0), new IndexedState("內容", null, T0), "bge-m3"))
                .isTrue();
    }

    @Test
    void changedContentOrNewerSourceRowIsReEmbedded() {
        assertThat(EmbeddingIndexRunner.needsEmbedding(doc("新內容", T0), new IndexedState("舊內容", "bge-m3", T0), "bge-m3"))
                .isTrue();
        assertThat(EmbeddingIndexRunner.needsEmbedding(doc("內容", T0.plusMinutes(1)),
                new IndexedState("內容", "bge-m3", T0), "bge-m3")).isTrue();
    }

    @Test
    void policyChunkWithoutTimestampIsComparedByContentOnly() {
        assertThat(EmbeddingIndexRunner.needsEmbedding(doc("段落", null), new IndexedState("段落", "bge-m3", T0), "bge-m3"))
                .isFalse();
    }

    // ---- readiness (task 103) ----

    private final ProductRepository products = mock(ProductRepository.class);
    private final PolicyCorpus policies = mock(PolicyCorpus.class);
    private final EmbeddingIndexService indexer = mock(EmbeddingIndexService.class);
    private final RetrievalService retrieval = mock(RetrievalService.class);
    private final LlmClient llm = mock(LlmClient.class);
    private final EmbeddingIndexRunner runner = new EmbeddingIndexRunner(products, mock(FaqRepository.class), policies,
            mock(DocEmbeddingRepository.class), indexer, retrieval, llm);

    @Test
    void indexIsDeclaredReadyOnlyAfterEmbeddingAndReload() {
        when(products.findAllForIndexing()).thenReturn(List.of(doc("內容", T0)));

        runner.run(null);

        InOrder order = inOrder(indexer, retrieval);
        order.verify(indexer).indexDoc(any());
        order.verify(retrieval).reload();
        order.verify(retrieval).markStartupIndexingDone();
    }

    @Test
    void indexIsNotDeclaredReadyWhenTheDatabaseFails() {
        when(products.findAllForIndexing()).thenThrow(new DataAccessResourceFailureException("down"));

        runner.run(null);

        verify(retrieval, never()).markStartupIndexingDone();
    }

    @Test
    void indexIsNotDeclaredReadyWhenTheReloadFails() {
        doThrow(new DataAccessResourceFailureException("down")).when(retrieval).reload();

        runner.run(null);

        verify(retrieval, never()).markStartupIndexingDone();
    }

    @Test
    void retryRebuildsTheIndexOnceTheModelIsBack() {
        when(products.findAllForIndexing()).thenReturn(List.of(doc("內容", T0)));
        when(llm.embed(any())).thenThrow(new OllamaUnavailableException("down", null)).thenReturn(new float[]{1});
        runner.run(null);
        clearInvocations(indexer);

        runner.retryUntilReady(); // model still down: one probe, no per-document attempts
        verify(indexer, never()).indexDoc(any());
        runner.retryUntilReady();
        verify(indexer).indexDoc(any());
        verify(retrieval, times(2)).reload(); // startup pass + successful retry
        verify(retrieval, times(2)).markStartupIndexingDone();

        when(retrieval.isReady()).thenReturn(true);
        runner.retryUntilReady();
        verify(indexer).indexDoc(any());
    }

    @Test
    void retryDoesNotRunBesideTheStartupPass() {
        runner.retryUntilReady();

        verify(llm, never()).embed(any());
    }

    private static IndexableDoc doc(String content, LocalDateTime updatedAt) {
        return new IndexableDoc("faq", "1", content, updatedAt);
    }
}
