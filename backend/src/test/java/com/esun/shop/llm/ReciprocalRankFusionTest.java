package com.esun.shop.llm;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class ReciprocalRankFusionTest {

    @Test
    void scoreIsSumOfReciprocalRanks() {
        List<ReciprocalRankFusion.Fused<String>> fused = ReciprocalRankFusion.fuse(
                List.of(List.of("a", "b"), List.of("b", "c")), 60);

        assertThat(fused).extracting(ReciprocalRankFusion.Fused::key).containsExactly("b", "a", "c");
        assertThat(fused.get(0).score()).isCloseTo(1.0 / 62 + 1.0 / 61, within(1e-12));
        assertThat(fused.get(1).score()).isCloseTo(1.0 / 61, within(1e-12));
        assertThat(fused.get(2).score()).isCloseTo(1.0 / 62, within(1e-12));
    }

    @Test
    void documentFoundByBothRetrieversBeatsTopOfOnlyOne() {
        List<ReciprocalRankFusion.Fused<String>> fused = ReciprocalRankFusion.fuse(
                List.of(List.of("vec-only", "x", "both"), List.of("kw-only", "y", "both")), 60);

        assertThat(fused.get(0).key()).isEqualTo("both");
    }

    @Test
    void tiesKeepFirstListFirst() {
        List<ReciprocalRankFusion.Fused<String>> fused = ReciprocalRankFusion.fuse(
                List.of(List.of("v1"), List.of("k1")), 60);

        assertThat(fused).extracting(ReciprocalRankFusion.Fused::key).containsExactly("v1", "k1");
    }

    @Test
    void weightsScaleEachListsContribution() {
        List<ReciprocalRankFusion.Fused<String>> fused = ReciprocalRankFusion.fuse(
                List.of(List.of("v1", "v2"), List.of("k1")), List.of(1.0, 0.5), 60);

        assertThat(fused).extracting(ReciprocalRankFusion.Fused::key).containsExactly("v1", "v2", "k1");
        assertThat(fused.get(2).score()).isCloseTo(0.5 / 61, within(1e-12));
    }

    @Test
    void weightCountMustMatchRankingCount() {
        assertThatThrownBy(() -> ReciprocalRankFusion.fuse(List.of(List.of("a")), List.of(1.0, 1.0), 60))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emptyInputsGiveEmptyResult() {
        assertThat(ReciprocalRankFusion.fuse(List.of(List.<String>of(), List.<String>of()), 60)).isEmpty();
    }
}
