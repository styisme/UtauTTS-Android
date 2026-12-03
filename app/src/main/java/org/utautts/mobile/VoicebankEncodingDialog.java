package org.utautts.mobile;

import android.app.Activity;
import android.net.Uri;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * ZIP 声库导入的编码选择框（参考 OpenUtau 的 voicebank installer）。
 *
 * 两个选择：
 * 1. 压缩包内文件名的解码形式（自动 / UTF-8 / Shift-JIS）；
 * 2. 压缩包内文本文件（oto.ini、character.txt、character.yaml 等）的解码形式。
 * 解压后文本会统一转成 UTF-8，所以用户只需要关心「源文件是什么编码」。
 */
public final class VoicebankEncodingDialog {

    public interface Callback {
        void onChosen(VoicebankInstaller.Encoding fileName, VoicebankInstaller.Encoding text);
    }

    private VoicebankEncodingDialog() {
    }

    public static void show(Activity activity, Uri uri, Callback callback) {
        String[] labels = {"自动检测", "UTF-8", "Shift-JIS"};
        VoicebankInstaller.Encoding[] values = {
                VoicebankInstaller.Encoding.AUTO,
                VoicebankInstaller.Encoding.UTF8,
                VoicebankInstaller.Encoding.SHIFT_JIS
        };

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (activity.getResources().getDisplayMetrics().density * 20);
        content.setPadding(padding, padding / 2, padding, 0);

        TextView fileTitle = new TextView(activity);
        fileTitle.setText("压缩包文件名编码");
        fileTitle.setTextSize(15);
        content.addView(fileTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Spinner fileSpinner = new Spinner(activity);
        fileSpinner.setAdapter(new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_dropdown_item, labels));
        content.addView(fileSpinner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView textTitle = new TextView(activity);
        textTitle.setText("包内文本编码");
        textTitle.setTextSize(15);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = padding / 2;
        content.addView(textTitle, titleParams);

        Spinner textSpinner = new Spinner(activity);
        textSpinner.setAdapter(new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_dropdown_item, labels));
        // 老 UTAU 声库多数是 Shift-JIS；自动检测已能覆盖大部分 UTF-8 包
        textSpinner.setSelection(0);
        content.addView(textSpinner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(activity);
        hint.setText("文件名乱码时请把第一项改成 Shift-JIS；oto.ini 读音乱码时改第二项。"
                + "解压后的文本会统一保存为 UTF-8。");
        hint.setTextSize(13);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintParams.topMargin = padding / 2;
        content.addView(hint, hintParams);

        // 小屏 / 横屏时编码说明可能放不下：整个内容放进 ScrollView
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);

        final AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle("导入声库：选择编码")
                .setView(scroll)
                .setPositiveButton("开始导入", null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    VoicebankInstaller.Encoding fileEncoding = values[fileSpinner.getSelectedItemPosition()];
                    VoicebankInstaller.Encoding textEncoding = values[textSpinner.getSelectedItemPosition()];
                    dialog.dismiss();
                    callback.onChosen(fileEncoding, textEncoding);
                }));
        dialog.show();
    }
}
