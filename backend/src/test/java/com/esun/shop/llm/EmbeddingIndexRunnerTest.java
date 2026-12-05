package com.esun.shop.llm;

import com.esun.shop.repository.DocEmbeddingRepository.IndexedState;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** The re-embedding rule of {@link EmbeddingIndexRunner#needsEmbedding}, including the embedding-model guard. */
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

    private static IndexableDoc doc(String content, LocalDateTime updatedAt) {
        return new IndexableDoc("faq", "1", content, updatedAt);
    }
}
