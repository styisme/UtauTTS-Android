package org.utautts.mobile;

/** 编辑页里的一个モーラ（含停顿）。 */
final class EditorMora {
    final int position;
    final String text;
    final String consonant;
    final String vowel;
    final boolean pause;
    int durationMs;
    int cents;

    EditorMora(int position, String text, String consonant, String vowel, boolean pause) {
        this.position = position;
        this.text = text == null ? "" : text;
        this.consonant = consonant == null ? "" : consonant;
        this.vowel = vowel == null ? "" : vowel;
        this.pause = pause;
    }
}
