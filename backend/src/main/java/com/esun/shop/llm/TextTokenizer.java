package com.esun.shop.llm;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tokenizer for the in-process BM25 index (task 090 R1). Chinese has no spaces, so a word tokenizer would see a whole
 * sentence as one token; a dictionary segmenter would be a new dependency. Overlapping character bigrams are the
 * classic dependency-free compromise: "退換貨" becomes "退換", "換貨", so a query sharing any two-character word with
 * a document still matches. A CJK run of exactly one character is kept as a unigram so it is not lost.
 *
 * <p>Latin letters and digits form lower-cased word tokens ("iPhone15" -> "iphone15"). Everything else (spaces,
 * punctuation, symbols) separates tokens. Input is NFKC-normalized first, so full-width "ＡＢＣ１" behaves like "ABC1".
 */
public final class TextTokenizer {

    private TextTokenizer() {
    }

    public static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return tokens;
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC);
        StringBuilder word = new StringBuilder();
        List<Integer> cjkRun = new ArrayList<>();
        int i = 0;
        while (i < normalized.length()) {
            int codePoint = normalized.codePointAt(i);
            i += Character.charCount(codePoint);
            if (isCjk(codePoint)) {
                flushWord(word, tokens);
                cjkRun.add(codePoint);
            } else if (Character.isLetterOrDigit(codePoint)) {
                flushCjk(cjkRun, tokens);
                word.appendCodePoint(codePoint);
            } else {
                flushWord(word, tokens);
                flushCjk(cjkRun, tokens);
            }
        }
        flushWord(word, tokens);
        flushCjk(cjkRun, tokens);
        return tokens;
    }

    static boolean isCjk(int codePoint) {
        Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
        return script == Character.UnicodeScript.HAN
                || script == Character.UnicodeScript.HIRAGANA
                || script == Character.UnicodeScript.KATAKANA
                || script == Character.UnicodeScript.HANGUL;
    }

    private static void flushWord(StringBuilder word, List<String> tokens) {
        if (!word.isEmpty()) {
            tokens.add(word.toString().toLowerCase(Locale.ROOT));
            word.setLength(0);
        }
    }

    private static void flushCjk(List<Integer> run, List<String> tokens) {
        if (run.size() == 1) {
            tokens.add(new String(Character.toChars(run.get(0))));
        } else {
            for (int j = 0; j + 1 < run.size(); j++) {
                tokens.add(new StringBuilder().appendCodePoint(run.get(j)).appendCodePoint(run.get(j + 1)).toString());
            }
        }
        run.clear();
    }
}
