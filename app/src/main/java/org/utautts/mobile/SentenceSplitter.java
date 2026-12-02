package org.utautts.mobile;

import java.util.ArrayList;
import java.util.List;

/**
 * 自动断句：把一段输入拆成适合逐句演唱的短句。
 *
 * 规则：
 * 1. 换行一律断开；
 * 2. 句末标点（。！？!?；;…）后断开，英文句点只在「后面是空白/结尾」时算句末；
 * 3. 单句过长（> {@link #MAX_LENGTH}）时，在最近的顿号/逗号/空格处再切一刀。
 *
 * 输出保留标点，方便读音器判断语气。
 */
final class SentenceSplitter {
    /** 单句最大字符数，超过则在弱标点处二次切分。 */
    private static final int MAX_LENGTH = 48;

    private SentenceSplitter() {
    }

    static List<String> split(String text) {
        List<String> sentences = new ArrayList<>();
        if (text == null) {
            return sentences;
        }
        StringBuilder buffer = new StringBuilder();
        for (int index = 0; index < text.length(); index++) {
            char c = text.charAt(index);
            if (c == '\r') {
                continue;
            }
            if (c == '\n') {
                flush(buffer, sentences);
                continue;
            }
            buffer.append(c);
            if (isSentenceEnd(text, index)) {
                flush(buffer, sentences);
            }
        }
        flush(buffer, sentences);
        return sentences;
    }

    private static boolean isSentenceEnd(String text, int index) {
        char c = text.charAt(index);
        if (c == '。' || c == '！' || c == '？' || c == '；' || c == '…'
                || c == '!' || c == '?' || c == ';') {
            return true;
        }
        if (c == '.') {
            // 「...」は一つの間隔として扱い、最後の点だけで切る
            if (index + 1 < text.length() && text.charAt(index + 1) == '.') {
                return false;
            }
            int next = index + 1;
            return next >= text.length() || Character.isWhitespace(text.charAt(next));
        }
        return false;
    }

    private static void flush(StringBuilder buffer, List<String> out) {
        String sentence = buffer.toString().trim();
        buffer.setLength(0);
        if (sentence.isEmpty()) {
            return;
        }
        while (sentence.length() > MAX_LENGTH) {
            int cut = lastWeakBreak(sentence, MAX_LENGTH);
            if (cut <= 0) {
                break;
            }
            out.add(sentence.substring(0, cut).trim());
            sentence = sentence.substring(cut).trim();
        }
        if (!sentence.isEmpty()) {
            out.add(sentence);
        }
    }

    /** 在 limit 之前找最后一个顿号、逗号或空格；找不到就取 limit。 */
    private static int lastWeakBreak(String sentence, int limit) {
        for (int index = Math.min(limit, sentence.length() - 1); index > 0; index--) {
            char c = sentence.charAt(index);
            if (c == '、' || c == '，' || c == ',' || c == ' ' || c == '　' || c == '：' || c == ':') {
                return index + 1;
            }
        }
        return limit;
    }
}
