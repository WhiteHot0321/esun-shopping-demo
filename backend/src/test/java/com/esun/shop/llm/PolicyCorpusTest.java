package com.esun.shop.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PolicyCorpusTest {

    @Test
    void splitsOnSecondLevelHeadingsAndPrefixesTheTitle() {
        String markdown = """
                # 退換貨政策（範例）

                > 範例說明，不會被索引。

                ## 申請條件

                到貨 7 天內可申請。
                ### 補充
                需保留包裝。

                ## 退款時間
                約 5-7 個工作天。
                """;

        List<PolicyCorpus.PolicyChunk> chunks = PolicyCorpus.parse("returns", markdown);

        assertThat(chunks).extracting(PolicyCorpus.PolicyChunk::sourceId).containsExactly("returns-1", "returns-2");
        assertThat(chunks.get(0).title()).isEqualTo("退換貨政策（範例）／申請條件");
        assertThat(chunks.get(0).content())
                .startsWith("退換貨政策（範例）｜申請條件\n到貨 7 天內可申請。")
                .contains("### 補充\n需保留包裝。")
                .doesNotContain("範例說明");
        assertThat(chunks.get(1).content()).isEqualTo("退換貨政策（範例）｜退款時間\n約 5-7 個工作天。");
    }

    @Test
    void handlesWindowsLineEndings() {
        List<PolicyCorpus.PolicyChunk> chunks = PolicyCorpus.parse("pay", "# 付款\r\n## 方式\r\n信用卡\r\n");

        assertThat(chunks.get(0).content()).isEqualTo("付款｜方式\n信用卡");
    }

    @Test
    void rejectsMalformedDocuments() {
        assertThatThrownBy(() -> PolicyCorpus.parse("x", "## 沒有標題\n內容"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("title");
        assertThatThrownBy(() -> PolicyCorpus.parse("x", "# 標題\n只有前言"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no '## ' sections");
        assertThatThrownBy(() -> PolicyCorpus.parse("x", "# 標題\n## 空段落\n\n## 下一段\n內容"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("empty");
        assertThatThrownBy(() -> PolicyCorpus.parse("Bad-Name", "# t\n## h\nb"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("file name");
        assertThatThrownBy(() -> PolicyCorpus.parse("averyveryverylongname", "# t\n## h\nb"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("longer than 20");
    }

    @Test
    void bundledPolicyDocumentsLoadWithUniqueShortIds() {
        PolicyCorpus corpus = new PolicyCorpus();

        assertThat(corpus.chunks()).hasSizeGreaterThanOrEqualTo(5);
        assertThat(corpus.chunks()).extracting(PolicyCorpus.PolicyChunk::sourceId)
                .doesNotHaveDuplicates()
                .allMatch(id -> id.length() <= 20)
                .contains("returns-1", "shipping-1", "payment-1", "warranty-1", "invoice-1");
        assertThat(corpus.chunks()).allMatch(chunk -> chunk.title().contains("（範例）"));
        assertThat(corpus.find("returns-1").content()).startsWith("退換貨政策（範例）｜申請條件");
        assertThat(corpus.find("nope-1")).isNull();
    }

    @Test
    void evaluationGoldenSetOnlyReferencesExistingPolicyChunks() throws IOException {
        // Section numbers are positional: renumbering a policy file must update support/eval.json too.
        PolicyCorpus corpus = new PolicyCorpus();
        JsonNode root;
        try (InputStream in = new ClassPathResource("support/eval.json").getInputStream()) {
            root = new ObjectMapper().readTree(in);
        }
        List<String> policyIds = new ArrayList<>();
        root.get("questions").forEach(question -> question.get("expected").forEach(expected -> {
            if (expected.asText().startsWith("policy:")) {
                policyIds.add(expected.asText().substring("policy:".length()));
            }
        }));

        assertThat(policyIds).isNotEmpty().allMatch(id -> corpus.find(id) != null);
    }
}
