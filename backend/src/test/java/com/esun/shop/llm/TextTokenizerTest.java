package com.esun.shop.llm;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextTokenizerTest {

    @Test
    void cjkRunsBecomeOverlappingBigrams() {
        assertThat(TextTokenizer.tokenize("退換貨")).containsExactly("退換", "換貨");
    }

    @Test
    void singleCjkCharacterBetweenSeparatorsIsKeptAsUnigram() {
        assertThat(TextTokenizer.tokenize("鞋，退貨")).containsExactly("鞋", "退貨");
    }

    @Test
    void latinAndDigitRunsAreLowerCasedWords() {
        assertThat(TextTokenizer.tokenize("iPhone15 Pro")).containsExactly("iphone15", "pro");
    }

    @Test
    void mixedScriptSplitsAtScriptBoundaryAndDropsPunctuation() {
        assertThat(TextTokenizer.tokenize("保固1年嗎？")).containsExactly("保固", "1", "年嗎");
        assertThat(TextTokenizer.tokenize("約 5-7 個工作天")).containsExactly("約", "5", "7", "個工", "工作", "作天");
    }

    @Test
    void fullWidthCharactersAreNormalized() {
        assertThat(TextTokenizer.tokenize("ＡＢＣ１２")).containsExactly("abc12");
    }

    @Test
    void emptyOrNullGivesNoTokens() {
        assertThat(TextTokenizer.tokenize("")).isEmpty();
        assertThat(TextTokenizer.tokenize(null)).isEmpty();
        assertThat(TextTokenizer.tokenize("？！ ，")).isEmpty();
    }
}
