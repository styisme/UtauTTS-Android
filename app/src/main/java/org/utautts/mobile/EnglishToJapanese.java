package org.utautts.mobile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * OpenUtau「EN to JA」音素器的轻量移植（Android 侧）。
 *
 * 完整 C# 版依赖 OpenUtau 的词典、YAML 替换表与大量别名探测；移动端直接照搬会
 * 引入整套 .NET 运行时。这里复用引擎已有的 en-arpasing G2P：先让引擎把英文
 * 转成 ARPAbet，再按 OpenUtau en2ja 模板的替换规则转成日语假名，最后交给
 * ja-kana 音素器合成。
 *
 * 设计目标不是 100% 还原 C# 的所有别名分支，而是保证：
 * - 英文单词能落到日语 CV 假名，不出现中文/英文音素硬塞进日语声库的怪音；
 * - 转换结果对常见 ARPAbet 稳定，未知音素走日语近似音；
 * - 合成时关闭自动语调（由调用方设置 apply_pitch=false），避免日语声库
 *   把英文句子的重音预测成奇怪的高低起伏。
 */
public final class EnglishToJapanese {

    private static final Map<String, String> VOWEL = new HashMap<>();
    private static final Map<String, String> CONS = new HashMap<>();
    private static final Map<String, String> CV = new HashMap<>();
    private static final Map<String, String> SPECIAL_CV = new HashMap<>();

    static {
        // ARPAbet 单元音 / 双元音 → 日语假名（参考 en2ja.template.yaml 的 replacements）
        VOWEL.put("aa", "あ");
        VOWEL.put("ae", "え");
        VOWEL.put("ah", "あ");
        VOWEL.put("ax", "あ");
        VOWEL.put("ao", "お");
        VOWEL.put("aw", "あう");
        VOWEL.put("ay", "あい");
        VOWEL.put("eh", "え");
        VOWEL.put("er", "あ");
        VOWEL.put("ey", "えい");
        VOWEL.put("ih", "い");
        VOWEL.put("iy", "い");
        VOWEL.put("ow", "おう");
        VOWEL.put("oy", "おい");
        VOWEL.put("uh", "う");
        VOWEL.put("uw", "う");
        VOWEL.put("a", "あ");
        VOWEL.put("e", "え");
        VOWEL.put("i", "い");
        VOWEL.put("o", "お");
        VOWEL.put("u", "う");

        // 辅音单独成 mora 时的假名（用于词尾 / 连续辅音）
        CONS.put("b", "ぶ");
        CONS.put("by", "び");
        CONS.put("ch", "ち");
        CONS.put("d", "ど");
        CONS.put("dh", "ず");
        CONS.put("dr", "じ");
        CONS.put("dx", "ら");
        CONS.put("f", "ふ");
        CONS.put("g", "ぐ");
        CONS.put("gy", "ぎ");
        CONS.put("h", "ほ");
        CONS.put("hh", "ほ");
        CONS.put("hy", "ひ");
        CONS.put("j", "じ");
        CONS.put("jh", "じ");
        CONS.put("k", "く");
        CONS.put("ky", "き");
        CONS.put("l", "る");
        CONS.put("m", "む");
        CONS.put("my", "み");
        CONS.put("n", "ん");
        CONS.put("ng", "ん");
        CONS.put("ny", "に");
        CONS.put("p", "ぷ");
        CONS.put("py", "ぴ");
        CONS.put("q", "く");
        CONS.put("r", "う");
        CONS.put("ry", "り");
        CONS.put("s", "す");
        CONS.put("sh", "し");
        CONS.put("t", "と");
        CONS.put("th", "す");
        CONS.put("tr", "ち");
        CONS.put("ts", "つ");
        CONS.put("v", "ヴ");
        CONS.put("w", "う");
        CONS.put("y", "い");
        CONS.put("z", "ず");
        CONS.put("zh", "し");

        // 基本 CV 表
        String[] vowels = {"a", "i", "u", "e", "o"};
        String[] k = {"か", "き", "く", "け", "こ"};
        String[] g = {"が", "ぎ", "ぐ", "げ", "ご"};
        String[] s = {"さ", "し", "す", "せ", "そ"};
        String[] z = {"ざ", "じ", "ず", "ぜ", "ぞ"};
        String[] t = {"た", "ち", "つ", "て", "と"};
        String[] d = {"だ", "ぢ", "づ", "で", "ど"};
        String[] n = {"な", "に", "ぬ", "ね", "の"};
        String[] h = {"は", "ひ", "ふ", "へ", "ほ"};
        String[] b = {"ば", "び", "ぶ", "べ", "ぼ"};
        String[] p = {"ぱ", "ぴ", "ぷ", "ぺ", "ぽ"};
        String[] m = {"ま", "み", "む", "め", "も"};
        String[] r = {"ら", "り", "る", "れ", "ろ"};
        String[] y = {"や", "い", "ゆ", "いぇ", "よ"};
        String[] w = {"わ", "うぃ", "う", "うぇ", "を"};
        putRow("k", vowels, k);
        putRow("g", vowels, g);
        putRow("s", vowels, s);
        putRow("z", vowels, z);
        putRow("t", vowels, t);
        putRow("d", vowels, d);
        putRow("n", vowels, n);
        putRow("h", vowels, h);
        putRow("hh", vowels, h);
        putRow("b", vowels, b);
        putRow("p", vowels, p);
        putRow("m", vowels, m);
        putRow("r", vowels, r);
        putRow("l", vowels, r);
        putRow("y", vowels, y);
        putRow("w", vowels, w);

        // 拗音 / 特殊音（对应 en2ja.template.yaml 的 wanakana 段）
        putSpecial("ky", "a", "きゃ");
        putSpecial("ky", "u", "きゅ");
        putSpecial("ky", "o", "きょ");
        putSpecial("gy", "a", "ぎゃ");
        putSpecial("gy", "u", "ぎゅ");
        putSpecial("gy", "o", "ぎょ");
        putSpecial("sh", "a", "しゃ");
        putSpecial("sh", "u", "しゅ");
        putSpecial("sh", "o", "しょ");
        putSpecial("ch", "a", "ちゃ");
        putSpecial("ch", "u", "ちゅ");
        putSpecial("ch", "o", "ちょ");
        putSpecial("ts", "a", "つぁ");
        putSpecial("ts", "i", "つぃ");
        putSpecial("ts", "e", "つぇ");
        putSpecial("ts", "o", "つぉ");
        putSpecial("ny", "a", "にゃ");
        putSpecial("ny", "u", "にゅ");
        putSpecial("ny", "o", "にょ");
        putSpecial("hy", "a", "ひゃ");
        putSpecial("hy", "u", "ひゅ");
        putSpecial("hy", "o", "ひょ");
        putSpecial("by", "a", "びゃ");
        putSpecial("by", "u", "びゅ");
        putSpecial("by", "o", "びょ");
        putSpecial("py", "a", "ぴゃ");
        putSpecial("py", "u", "ぴゅ");
        putSpecial("py", "o", "ぴょ");
        putSpecial("my", "a", "みゃ");
        putSpecial("my", "u", "みゅ");
        putSpecial("my", "o", "みょ");
        putSpecial("ry", "a", "りゃ");
        putSpecial("ry", "u", "りゅ");
        putSpecial("ry", "o", "りょ");

        // 单辅音的特殊 CV（辅音行不规则时）
        CV.put("sh:i", "し");
        CV.put("ch:i", "ち");
        CV.put("ts:u", "つ");
        CV.put("j:i", "じ");
        CV.put("jh:i", "じ");
        CV.put("th:a", "さ");
        CV.put("th:i", "し");
        CV.put("th:u", "す");
        CV.put("th:e", "せ");
        CV.put("th:o", "そ");
        CV.put("dh:a", "ざ");
        CV.put("dh:i", "じ");
        CV.put("dh:u", "ず");
        CV.put("dh:e", "ぜ");
        CV.put("dh:o", "ぞ");
        CV.put("v:a", "ヴぁ");
        CV.put("v:i", "ヴぃ");
        CV.put("v:u", "ヴ");
        CV.put("v:e", "ヴぇ");
        CV.put("v:o", "ヴぉ");
        CV.put("f:a", "ふぁ");
        CV.put("f:i", "ふぃ");
        CV.put("f:u", "ふ");
        CV.put("f:e", "ふぇ");
        CV.put("f:o", "ふぉ");
    }

    private EnglishToJapanese() {
    }

    /**
     * 把 en-arpasing 的 reading（例如 "HH AH0 L OW1"）转成假名。
     * 保持词边界：遇到 "|" 插入空格；其它未知符号跳过。
     */
    public static String fromArpabet(String reading) {
        if (reading == null || reading.isEmpty()) {
            return "";
        }
        // 去掉 OpenUtau 可能带的重音符 / 词边界，按空白拆开
        String cleaned = reading.replace('|', ' ').replaceAll("[\\p{Punct}&&[^']]", " ");
        String[] raw = cleaned.trim().split("\\s+");
        List<String> tokens = new ArrayList<>();
        for (String item : raw) {
            if (item.isEmpty()) {
                continue;
            }
            // 去掉数字重音标记（AH0 / OW1）
            String token = item.toLowerCase(Locale.ROOT).replaceAll("[0-9]", "");
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }

        StringBuilder out = new StringBuilder();
        List<String> pending = new ArrayList<>();
        for (String token : tokens) {
            if (token.equals("|") || token.equals("punc")) {
                flushConsonants(out, pending);
                appendSpace(out);
                continue;
            }
            if (VOWEL.containsKey(token)) {
                String vowel = VOWEL.get(token);
                if (!pending.isEmpty()) {
                    out.append(cv(pending, vowel));
                    pending.clear();
                } else {
                    out.append(vowel);
                }
                continue;
            }
            if (CONS.containsKey(token)) {
                pending.add(token);
                continue;
            }
            // 未知音素：按字母近似，避免整句失败
            pending.add(token);
        }
        flushConsonants(out, pending);
        return out.toString().trim();
    }

    private static void flushConsonants(StringBuilder out, List<String> pending) {
        for (String consonant : pending) {
            out.append(CONS.getOrDefault(consonant, ""));
        }
        pending.clear();
    }

    private static void appendSpace(StringBuilder out) {
        if (out.length() > 0 && out.charAt(out.length() - 1) != ' ') {
            out.append(' ');
        }
    }

    /**
     * 一个辅音簇 + 元音。单辅音查 CV 表；拗音簇查特殊表；更长的簇把前面的
     * 辅音各自成 mora，最后一个辅音与元音拼成 CV。
     */
    private static String cv(List<String> cluster, String vowel) {
        if (cluster.isEmpty()) {
            return vowel;
        }
        String last = cluster.get(cluster.size() - 1);
        String key = vowelKey(vowel);
        String rest = vowel.length() > 1 ? vowel.substring(1) : "";
        if (key.isEmpty()) {
            // 未知双元音：拆成两段，先拼主元音，再补第二个元音
            String first = vowel.substring(0, 1);
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < cluster.size() - 1; i++) {
                builder.append(CONS.getOrDefault(cluster.get(i), ""));
            }
            builder.append(cv(cluster.subList(cluster.size() - 1, cluster.size()), first));
            builder.append(rest);
            return builder.toString();
        }
        if (cluster.size() >= 1) {
            String clusterKey = join(cluster, cluster.size());
            String special = SPECIAL_CV.get(clusterKey + ":" + key);
            if (special != null) {
                return special + rest;
            }
        }
        String direct = CV.get(last + ":" + key);
        if (direct != null) {
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < cluster.size() - 1; i++) {
                builder.append(CONS.getOrDefault(cluster.get(i), ""));
            }
            builder.append(direct).append(rest);
            return builder.toString();
        }
        // 没有对应 CV：辅音单独成 mora，再加元音
        StringBuilder builder = new StringBuilder();
        for (String consonant : cluster) {
            builder.append(CONS.getOrDefault(consonant, ""));
        }
        return builder.append(vowel).toString();
    }

    private static String vowelKey(String vowel) {
        switch (vowel) {
            case "あ":
            case "あい":
            case "あう":
                return "a";
            case "い":
            case "いぇ":
                return "i";
            case "う":
            case "うぃ":
            case "うぇ":
                return "u";
            case "え":
            case "えい":
                return "e";
            case "お":
            case "おう":
            case "おい":
                return "o";
            default:
                return "";
        }
    }

    private static String join(List<String> items, int endExclusive) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < endExclusive; i++) {
            builder.append(items.get(i));
        }
        return builder.toString();
    }

    private static void putRow(String consonant, String[] vowels, String[] kana) {
        for (int i = 0; i < vowels.length && i < kana.length; i++) {
            CV.put(consonant + ":" + vowels[i], kana[i]);
        }
    }

    private static void putSpecial(String consonant, String vowel, String kana) {
        SPECIAL_CV.put(consonant + ":" + vowel, kana);
    }
}
