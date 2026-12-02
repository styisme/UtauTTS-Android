package org.utautts.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 合成設定。エンジンの settings テーブル（internal/settings）の可視項目に対応する。
 * 未変更の項目はエンジン既定値のまま送らない、という方針ではなく常に明示値を送る
 * （UI に出している以上、表示値と実際の合成結果を一致させるため）。
 */
public final class SynthSettings {
    private static final String PREFS = "synth_settings";

    public static final int DEFAULT_MORA = 120;
    public static final int DEFAULT_PAUSE = 180;
    public static final int DEFAULT_LEAD = 0;
    public static final float DEFAULT_INTONATION = 4.0f;

    public int mora = DEFAULT_MORA;
    public int pause = DEFAULT_PAUSE;
    public int lead = DEFAULT_LEAD;
    public float intonation = DEFAULT_INTONATION;
    public boolean boundary = true;
    public boolean stretch = true;
    public boolean pauseContext = true;
    public boolean timingWarp = true;
    public boolean microprosody = true;

    public static SynthSettings load(Context context) {
        SynthSettings settings = new SynthSettings();
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        settings.mora = prefs.getInt("mora_duration_ms", DEFAULT_MORA);
        settings.pause = prefs.getInt("pause_duration_ms", DEFAULT_PAUSE);
        settings.lead = prefs.getInt("leading_preutterance_ms", DEFAULT_LEAD);
        settings.intonation = prefs.getFloat("intonation_strength", DEFAULT_INTONATION);
        settings.boundary = prefs.getBoolean("boundary_tone", true);
        settings.stretch = prefs.getBoolean("stretch_adapt", true);
        settings.pauseContext = prefs.getBoolean("pause_context", true);
        settings.timingWarp = prefs.getBoolean("timing_warp", true);
        settings.microprosody = prefs.getBoolean("microprosody", true);
        return settings;
    }

    public void save(Context context) {
        SharedPreferences.Editor editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        editor.putInt("mora_duration_ms", mora);
        editor.putInt("pause_duration_ms", pause);
        editor.putInt("leading_preutterance_ms", lead);
        editor.putFloat("intonation_strength", intonation);
        editor.putBoolean("boundary_tone", boundary);
        editor.putBoolean("stretch_adapt", stretch);
        editor.putBoolean("pause_context", pauseContext);
        editor.putBoolean("timing_warp", timingWarp);
        editor.putBoolean("microprosody", microprosody);
        editor.apply();
    }

    public void reset() {
        mora = DEFAULT_MORA;
        pause = DEFAULT_PAUSE;
        lead = DEFAULT_LEAD;
        intonation = DEFAULT_INTONATION;
        boundary = true;
        stretch = true;
        pauseContext = true;
        timingWarp = true;
        microprosody = true;
    }

    /** エンジンの settings マップ（ID → 生の JSON 値）を作る。 */
    public JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("mora_duration_ms", mora);
        json.put("pause_duration_ms", pause);
        json.put("leading_preutterance_ms", lead);
        json.put("intonation_strength", round(intonation));
        json.put("boundary_tone", boundary);
        json.put("stretch_adapt", stretch);
        json.put("pause_context", pauseContext);
        json.put("timing_warp", timingWarp);
        json.put("microprosody", microprosody);
        return json;
    }

    private static double round(float value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
