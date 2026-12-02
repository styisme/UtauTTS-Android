package org.utautts.mobile;

import android.app.Application;

import com.google.android.material.color.DynamicColors;

/**
 * Android 12 以降では Material You の動的配色を有効にする。
 * それ未満では Theme.Material3 の baseline 配色がそのまま使われる。
 */
public class UtauTTSApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        DynamicColors.applyToActivitiesIfAvailable(this);
    }
}
