package com.esun.shop.integration;

import com.esun.shop.llm.LlmClient;
import com.esun.shop.llm.PolicyCorpus;
import com.esun.shop.llm.RetrievalMode;
import com.esun.shop.llm.RetrievalService;
import com.esun.shop.llm.SearchResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Offline retrieval evaluation for task 090 R1: runs the golden set in {@code support/eval.json} through all three
 * retrieval modes against a REAL Ollama and reports recall@4 and MRR@10. Local only - CI has no Ollama - so it is
 * disabled unless {@code -Drag.eval=true}:
 *
 * <pre>
 * cd backend
 * mvn test -Drag.eval=true -Dtest=RetrievalEvaluationTest -Djacoco.skip=true
 * </pre>
 *
 * The usual Testcontainers MySQL (legacy chain) supplies products and FAQ; the startup indexer embeds them and the
 * policy chunks with the configured embedding model ({@code OLLAMA_EMBED_MODEL}, default bge-m3). The report is
 * printed and written to {@code target/rag-eval-report.md}.
 */
@Tag("rag-eval")
@EnabledIfSystemProperty(named = "rag.eval", matches = "true")
@TestPropertySource(properties = {"llm.provider=ollama", "llm.indexing.enabled=true", "llm.ollama.timeout-seconds=120"})
class RetrievalEvaluationTest extends AbstractMySqlIntegrationTest {
    private static final int RECALL_K = 4;
    private static final int MRR_DEPTH = 10;

    @Autowired
    private RetrievalService retrievalService;

    @Autowired
    private LlmClient llmClient;

    @Autowired
    private PolicyCorpus policyCorpus;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void reportRecallAndMrrForEveryMode() throws IOException {
        String model = llmClient.embedModel();
        int products = jdbc.queryForObject("SELECT COUNT(*) FROM product WHERE deleted_at IS NULL", Integer.class);
        int faqs = jdbc.queryForObject("SELECT COUNT(*) FROM faq", Integer.class);
        int embedded = jdbc.queryForObject("SELECT COUNT(*) FROM doc_embedding WHERE embed_model = ?", Integer.class, model);
        // Without a complete index the numbers would be meaningless (e.g. Ollama down or the model not pulled).
        assertThat(embedded).as("rows embedded with %s", model).isEqualTo(products + faqs + policyCorpus.chunks().size());

        List<Question> questions = loadQuestions();
        StringBuilder report = new StringBuilder();
        report.append("Embedding model: ").append(model).append("; corpus: ").append(products).append(" products, ")
                .append(faqs).append(" FAQ, ").append(policyCorpus.chunks().size()).append(" policy chunks; ")
                .append(questions.size()).append(" questions\n\n");
        report.append("| mode | recall@").append(RECALL_K).append(" | MRR@").append(MRR_DEPTH)
                .append(" | questions with no relevant source in top ").append(RECALL_K).append(" |\n|---|---|---|---|\n");
        StringBuilder detail = new StringBuilder("\nPer question (top ").append(RECALL_K).append("):\n");

        for (RetrievalMode mode : RetrievalMode.values()) {
            double recallSum = 0;
            double reciprocalRankSum = 0;
            List<String> misses = new ArrayList<>();
            for (Question question : questions) {
                List<String> ranked = retrievalService.search(question.text(), MRR_DEPTH, mode).stream()
                        .map(RetrievalEvaluationTest::key).toList();
                List<String> top = ranked.subList(0, Math.min(RECALL_K, ranked.size()));
                long found = question.expected().stream().filter(top::contains).count();
                recallSum += (double) found / question.expected().size();
                for (int rank = 0; rank < ranked.size(); rank++) {
                    if (question.expected().contains(ranked.get(rank))) {
                        reciprocalRankSum += 1.0 / (rank + 1);
                        break;
                    }
                }
                if (found == 0) {
                    misses.add(question.id());
                }
                detail.append(String.format(Locale.ROOT, "- %s %-6s %s -> %s%n",
                        question.id(), mode.name().toLowerCase(Locale.ROOT), question.expected(), top));
            }
            report.append(String.format(Locale.ROOT, "| %s | %.3f | %.3f | %s |%n", mode.name().toLowerCase(Locale.ROOT),
                    recallSum / questions.size(), reciprocalRankSum / questions.size(),
                    misses.isEmpty() ? "-" : String.join(", ", misses)));
        }

        String output = report.append(detail).toString();
        System.out.println("\n=== RAG retrieval evaluation ===\n" + output);
        Files.writeString(Path.of("target", "rag-eval-report.md"), output, StandardCharsets.UTF_8);
    }

    private static String key(SearchResult result) {
        return result.sourceType() + ":" + result.sourceId();
    }

    private static List<Question> loadQuestions() throws IOException {
        try (InputStream in = new ClassPathResource("support/eval.json").getInputStream()) {
            JsonNode root = new ObjectMapper().readTree(in);
            List<Question> questions = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            for (JsonNode node : root.get("questions")) {
                List<String> expected = new ArrayList<>();
                node.get("expected").forEach(value -> expected.add(value.asText()));
                Question question = new Question(node.get("id").asText(), node.get("question").asText(), expected);
                assertThat(ids.add(question.id())).as("duplicate id %s", question.id()).isTrue();
                assertThat(expected).as("expected sources of %s", question.id()).isNotEmpty();
                questions.add(question);
            }
            return questions;
        }
    }

    private record Question(String id, String text, List<String> expected) {
    }
}
