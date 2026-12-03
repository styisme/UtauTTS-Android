package org.utautts.mobile;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 界面与对话行为的轻量偏好。
 *
 * 和 {@link SynthSettings} 分开：那边是发给引擎的 settings 表，这边只影响 App 自己的交互，
 * 不会进入 synthesize 请求，避免把 UI 开关误当成合成参数。
 */
public final class AppPrefs {
    private static final String PREFS = "app_prefs";

    /** 默认合成语言，对应 ChatActivity.PLANS 的下标；0 = 自动。 */
    public int plan = 0;
    /** 默认模型 id，空串表示引擎默认（列表第一项）。 */
    public String modelId = "";
    /** Android TTS 服务使用的声库目录名；空串表示引擎返回的第一个声库。 */
    public String ttsBankId = "";
    /** 合成/朗读时自动滚到底部。 */
    public boolean autoScroll = true;
    /** 朗读时提亮并轻微放大立绘。 */
    public boolean portraitHighlight = true;
    /** 外部歌手文件夹（SAF tree URI）；启动时自动扫描新增歌手。 */
    public String externalSingerUri = "";

    public static AppPrefs load(Context context) {
        AppPrefs prefs = new AppPrefs();
        SharedPreferences store = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.plan = store.getInt("plan", 0);
        prefs.modelId = store.getString("model_id", "");
        prefs.ttsBankId = store.getString("tts_bank_id", "");
        prefs.autoScroll = store.getBoolean("auto_scroll", true);
        prefs.portraitHighlight = store.getBoolean("portrait_highlight", true);
        prefs.externalSingerUri = store.getString("external_singer_uri", "");
        return prefs;
    }

    public void save(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt("plan", plan)
                .putString("model_id", modelId)
                .putString("tts_bank_id", ttsBankId)
                .putBoolean("auto_scroll", autoScroll)
                .putBoolean("portrait_highlight", portraitHighlight)
                .putString("external_singer_uri", externalSingerUri)
                .apply();
    }
}
