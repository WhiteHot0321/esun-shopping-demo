package com.esun.shop.llm;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class Bm25IndexTest {

    private static final List<String> CORPUS = List.of(
            "退換貨政策：商品到貨 7 天內可申請退貨",       // 0
            "運送政策：一般商品下單後 2-3 個工作天內出貨",  // 1
            "付款政策：支援信用卡付款與貨到付款",           // 2
            "保固政策：一般商品保固期為 1 年");             // 3

    @Test
    void ranksTheDocumentSharingTheRarestTermsFirst() {
        Bm25Index index = new Bm25Index(CORPUS);

        List<Bm25Index.Hit> hits = index.search("可以用信用卡付款嗎", 10);

        assertThat(hits).isNotEmpty();
        assertThat(hits.get(0).docIndex()).isEqualTo(2);
    }

    @Test
    void returnsOnlyMatchingDocumentsUpToTheLimit() {
        Bm25Index index = new Bm25Index(CORPUS);

        assertThat(index.search("海外配送", 10)).isEmpty();
        assertThat(index.search("政策", 2)).hasSize(2);
    }

    @Test
    void termInEveryDocumentStillHasNonNegativeWeight() {
        Bm25Index index = new Bm25Index(CORPUS);

        assertThat(index.idf("政策")).isGreaterThan(0);
        assertThat(index.idf("退貨")).isGreaterThan(index.idf("政策"));
    }

    @Test
    void shorterDocumentWinsForTheSameTermFrequency() {
        Bm25Index index = new Bm25Index(List.of("保固 說明 說明 說明 說明 說明 說明", "保固 說明"));

        List<Bm25Index.Hit> hits = index.search("保固", 10);

        assertThat(hits).extracting(Bm25Index.Hit::docIndex).containsExactly(1, 0);
    }

    @Test
    void scoreMatchesTheBm25FormulaForASingleTerm() {
        // Two docs: "ab" -> tokens [ab]; "ab cd" -> [ab, cd]; avgdl = 1.5, N = 2, df(cd) = 1.
        Bm25Index index = new Bm25Index(List.of("ab", "ab cd"), 1.2, 0.75);

        double idf = Math.log(1 + (2 - 1 + 0.5) / (1 + 0.5));
        double expected = idf * (1 * 2.2) / (1 + 1.2 * (1 - 0.75 + 0.75 * (2 / 1.5)));
        List<Bm25Index.Hit> hits = index.search("cd", 10);

        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).score()).isCloseTo(expected, within(1e-12));
    }

    @Test
    void repeatedQueryTermsCountOnce() {
        Bm25Index index = new Bm25Index(CORPUS);

        assertThat(index.search("退貨 退貨 退貨", 1).get(0).score())
                .isEqualTo(index.search("退貨", 1).get(0).score());
    }

    @Test
    void emptyCorpusOrZeroLimitReturnsNothing() {
        assertThat(new Bm25Index(List.of()).search("退貨", 5)).isEmpty();
        assertThat(new Bm25Index(CORPUS).search("退貨", 0)).isEmpty();
    }
}
