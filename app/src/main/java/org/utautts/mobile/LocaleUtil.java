package org.utautts.mobile;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

/**
 * アプリ内言語の切り替え。AppCompat 1.6 以降の per-app language API を使う。
 * API 33 以上では OS の「アプリごとの言語」設定にも反映され、
 * 33 未満では AppCompat が自前で保存・再生成する。
 */
public final class LocaleUtil {
    public static final String AUTO = "";
    public static final String ZH = "zh-CN";
    public static final String EN = "en";
    public static final String JA = "ja";

    private LocaleUtil() {
    }

    /** @param tag "" でシステム追従、それ以外は BCP-47 タグ。 */
    public static void apply(String tag) {
        if (tag == null || tag.isEmpty()) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList());
        } else {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag));
        }
    }

    /** 現在アプリが保持している言語タグ。空ならシステム追従。 */
    public static String current() {
        LocaleListCompat locales = AppCompatDelegate.getApplicationLocales();
        if (locales.isEmpty()) {
            return AUTO;
        }
        String tag = locales.toLanguageTags();
        if (tag.startsWith("zh")) {
            return ZH;
        }
        if (tag.startsWith("ja")) {
            return JA;
        }
        if (tag.startsWith("en")) {
            return EN;
        }
        return AUTO;
    }
}
