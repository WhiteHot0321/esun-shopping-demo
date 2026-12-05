package com.esun.shop.integration;

import com.esun.shop.model.DocEmbedding;
import com.esun.shop.repository.DocEmbeddingRepository;
import com.esun.shop.repository.DocEmbeddingRepository.IndexedState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Task 090 R1 against the real legacy schema chain (including DB/17_rag_policy_source.sql): policy rows are accepted
 * by the ENUM, the embedding model is stored and read back, and stale policy chunks can be pruned.
 */
class DocEmbeddingRepositoryIntegrationTest extends AbstractMySqlIntegrationTest {

    @Autowired
    private DocEmbeddingRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM doc_embedding WHERE source_type = 'policy' OR source_id LIKE 'R1-%'");
    }

    @Test
    void storesPolicyRowsWithTheirEmbeddingModel() {
        repository.upsert("policy", "returns-1", "退換貨政策｜申請條件", new float[]{0.1f, 0.2f}, "bge-m3");
        repository.upsert("faq", "R1-1", "舊列", new float[]{1, 0}, null);

        Map<String, IndexedState> policies = repository.findIndexState("policy");
        assertThat(policies).containsOnlyKeys("returns-1");
        assertThat(policies.get("returns-1").embedModel()).isEqualTo("bge-m3");
        assertThat(policies.get("returns-1").content()).isEqualTo("退換貨政策｜申請條件");
        assertThat(repository.findIndexState("faq").get("R1-1").embedModel()).isNull();

        DocEmbedding loaded = repository.findAll().stream()
                .filter(doc -> doc.getSourceId().equals("returns-1")).findFirst().orElseThrow();
        assertThat(loaded.getEmbedModel()).isEqualTo("bge-m3");
        assertThat(loaded.getEmbedding()).containsExactly(0.1f, 0.2f);
    }

    @Test
    void reEmbeddingWithAnotherModelReplacesTheModelAndVector() {
        repository.upsert("policy", "returns-1", "內容", new float[]{1, 0}, "nomic-embed-text");
        repository.upsert("policy", "returns-1", "內容", new float[]{0, 0, 1}, "bge-m3");

        DocEmbedding loaded = repository.findAll().stream()
                .filter(doc -> doc.getSourceId().equals("returns-1")).findFirst().orElseThrow();
        assertThat(loaded.getEmbedModel()).isEqualTo("bge-m3");
        assertThat(loaded.getEmbedding()).hasSize(3);
    }

    @Test
    void deleteAllExceptRemovesOnlyStaleRowsOfThatSourceType() {
        repository.upsert("policy", "returns-1", "a", new float[]{1}, "bge-m3");
        repository.upsert("policy", "returns-9", "b", new float[]{1}, "bge-m3");
        repository.upsert("faq", "R1-2", "c", new float[]{1}, "bge-m3");

        assertThat(repository.deleteAllExcept("policy", List.of("returns-1"))).isEqualTo(1);
        assertThat(repository.findIndexState("policy")).containsOnlyKeys("returns-1");
        assertThat(repository.findIndexState("faq")).containsKey("R1-2");

        assertThat(repository.deleteAllExcept("policy", List.of())).isEqualTo(1);
        assertThat(repository.findIndexState("policy")).isEmpty();
    }
}
