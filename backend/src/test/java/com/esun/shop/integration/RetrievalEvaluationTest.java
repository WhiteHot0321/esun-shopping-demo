package com.esun.shop.integration;

import com.esun.shop.llm.HybridSettings;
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
 * Offline retrieval evaluation for task 090 R1: runs the golden set in {@code support/eval.json} (semantic and keyword
 * questions) through vector, BM25 and a fixed grid of hybrid settings against a REAL Ollama and reports recall@4 and
 * MRR@10, overall and per question type. Local only - CI has no Ollama - so it is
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
        List<String> types = questions.stream().map(Question::type).distinct().sorted().toList();
        StringBuilder report = new StringBuilder();
        report.append("Embedding model: ").append(model).append("; corpus: ").append(products).append(" products, ")
                .append(faqs).append(" FAQ, ").append(policyCorpus.chunks().size()).append(" policy chunks; ")
                .append(questions.size()).append(" questions (");
        for (String type : types) {
            report.append(type).append(' ').append(questions.stream().filter(q -> q.type().equals(type)).count()).append(' ');
        }
        report.append(")\n\nrecall@").append(RECALL_K).append(" / MRR@").append(MRR_DEPTH)
                .append(". Configured hybrid: ").append(retrievalService.hybridSettings()).append("\n\n");
        report.append("| variant | all recall | all MRR |");
        types.forEach(type -> report.append(' ').append(type).append(" recall | ").append(type).append(" MRR |"));
        report.append(" misses (no relevant source in top ").append(RECALL_K).append(") |\n|---|---|---|");
        types.forEach(type -> report.append("---|---|"));
        report.append("---|\n");

        StringBuilder detail = new StringBuilder("\nPer question (top ").append(RECALL_K).append("):\n");
        for (Variant variant : variants()) {
            List<Score> scores = new ArrayList<>();
            for (Question question : questions) {
                List<String> ranked = retrievalService.search(question.text(), MRR_DEPTH, variant.mode(), variant.settings())
                        .stream().map(RetrievalEvaluationTest::key).toList();
                scores.add(score(question, ranked));
                if (variant.detailed()) {
                    detail.append(String.format(Locale.ROOT, "- %s %-22s %s -> %s%n", question.id(), variant.name(),
                            question.expected(), ranked.subList(0, Math.min(RECALL_K, ranked.size()))));
                }
            }
            report.append("| ").append(variant.name()).append(" | ").append(summary(scores, null));
            types.forEach(type -> report.append(' ').append(summary(scores, type)));
            List<String> misses = scores.stream().filter(score -> score.recall() == 0).map(score -> score.question().id()).toList();
            report.append(' ').append(misses.isEmpty() ? "-" : String.join(", ", misses)).append(" |\n");
        }

        String output = report.append(detail).toString();
        System.out.println("\n=== RAG retrieval evaluation ===\n" + output);
        Files.writeString(Path.of("target", "rag-eval-report.md"), output, StandardCharsets.UTF_8);
    }

    /**
     * Pure vector, pure BM25, and a small fixed grid of hybrid settings (candidate depth 5/10/20, RRF k 10/60, BM25
     * weight 1.0/0.5). The grid is fixed up front so the choice is not tuned per question.
     */
    private static List<Variant> variants() {
        List<Variant> variants = new ArrayList<>();
        variants.add(new Variant("vector", RetrievalMode.VECTOR, HybridSettings.DESIGN_DEFAULT, true));
        variants.add(new Variant("bm25", RetrievalMode.BM25, HybridSettings.DESIGN_DEFAULT, true));
        for (int candidates : new int[]{20, 10, 5}) {
            for (int k : new int[]{60, 10}) {
                for (double weight : new double[]{1.0, 0.5}) {
                    HybridSettings settings = new HybridSettings(candidates, k, weight);
                    boolean design = settings.equals(HybridSettings.DESIGN_DEFAULT);
                    variants.add(new Variant(String.format(Locale.ROOT, "hybrid c%d k%d w%.1f", candidates, k, weight),
                            RetrievalMode.HYBRID, settings, design));
                }
            }
        }
        return variants;
    }

    private static Score score(Question question, List<String> ranked) {
        List<String> top = ranked.subList(0, Math.min(RECALL_K, ranked.size()));
        long found = question.expected().stream().filter(top::contains).count();
        double reciprocalRank = 0;
        for (int rank = 0; rank < ranked.size(); rank++) {
            if (question.expected().contains(ranked.get(rank))) {
                reciprocalRank = 1.0 / (rank + 1);
                break;
            }
        }
        return new Score(question, (double) found / question.expected().size(), reciprocalRank);
    }

    /** "recall | MRR |" over all scores ({@code type == null}) or one question type. */
    private static String summary(List<Score> scores, String type) {
        List<Score> selected = scores.stream().filter(score -> type == null || score.question().type().equals(type)).toList();
        double recall = selected.stream().mapToDouble(Score::recall).average().orElse(0);
        double mrr = selected.stream().mapToDouble(Score::reciprocalRank).average().orElse(0);
        return String.format(Locale.ROOT, "%.3f | %.3f |", recall, mrr);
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
                Question question = new Question(node.get("id").asText(), node.get("type").asText(),
                        node.get("question").asText(), expected);
                assertThat(question.type()).as("type of %s", question.id()).isIn("semantic", "keyword");
                assertThat(ids.add(question.id())).as("duplicate id %s", question.id()).isTrue();
                assertThat(expected).as("expected sources of %s", question.id()).isNotEmpty();
                questions.add(question);
            }
            return questions;
        }
    }

    private record Question(String id, String type, String text, List<String> expected) {
    }

    private record Variant(String name, RetrievalMode mode, HybridSettings settings, boolean detailed) {
    }

    private record Score(Question question, double recall, double reciprocalRank) {
    }
}
