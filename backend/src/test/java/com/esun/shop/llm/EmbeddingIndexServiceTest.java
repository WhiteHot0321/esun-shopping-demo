package com.esun.shop.llm;

import com.esun.shop.repository.DocEmbeddingRepository;
import com.esun.shop.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmbeddingIndexServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private DocEmbeddingRepository docEmbeddingRepository;

    @Mock
    private LlmClient llmClient;

    @Mock
    private RetrievalService retrievalService;

    private EmbeddingIndexService service;
    private final IndexableDoc doc = new IndexableDoc("policy", "returns-1", "退換貨政策｜申請條件", null);

    @BeforeEach
    void setUp() {
        service = new EmbeddingIndexService(productRepository, docEmbeddingRepository, llmClient, retrievalService);
        when(llmClient.embed(anyString())).thenReturn(new float[]{0.1f, 0.2f});
        when(llmClient.embedModel()).thenReturn("bge-m3");
    }

    @Test
    void storesTheEmbeddingTogetherWithTheModelThatProducedIt() {
        assertThat(service.indexDoc(doc)).isTrue();

        verify(docEmbeddingRepository).upsert(eq("policy"), eq("returns-1"), eq("退換貨政策｜申請條件"), any(float[].class), eq("bge-m3"));
    }

    @Test
    void databaseFailureIsReportedAsSkippedInsteadOfThrown() {
        // e.g. a dev database whose doc_embedding has no embed_model column yet (DB/17 not applied)
        doThrow(new DataIntegrityViolationException("Unknown column 'embed_model'"))
                .when(docEmbeddingRepository).upsert(anyString(), anyString(), anyString(), any(float[].class), anyString());

        assertThat(service.indexDoc(doc)).isFalse();
    }
}
