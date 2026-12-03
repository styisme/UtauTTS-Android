package org.utautts.mobile;

import android.content.Intent;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 一句话的完整编辑页（钢琴卷帘 / 音素 / 信息）。
 *
 * 从对话卡片长按声库头像进入；返回时把 text、reading、逐 mora 时长和手动音高
 * 写回卡片，主界面按整句合成而不是再次自动断句。
 */
public class UtteranceEditorActivity extends AppCompatActivity {
    public static final String EXTRA_TEXT = "text";
    public static final String EXTRA_READING = "reading";
    public static final String EXTRA_BANK_ID = "bank_id";
    public static final String EXTRA_BANK_NAME = "bank_name";
    public static final String EXTRA_LANGUAGE = "language";
    public static final String EXTRA_PHONEMIZER = "phonemizer";
    public static final String EXTRA_MODEL_ID = "model_id";
    public static final String EXTRA_DURATIONS = "mora_durations";
    public static final String EXTRA_DURATIONS_EDITED = "mora_durations_edited";
    public static final String EXTRA_PITCH_JSON = "manual_pitch_json";

    private static final int MAX_CENTS = 800;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private Engine engine;
    private boolean engineAcquired;
    private SynthSettings settings;
    private MediaPlayer player;
    private boolean busy;
    private boolean updatingSliders;

    private String text;
    private String reading = "";
    private String analyzedText = "";
    private String bankId;
    private String bankName;
    private String language = "ja";
    private String phonemizer = "ja-kana";
    private String modelId = "";
    private String initialPitchJson = "";

    private final List<EditorMora> morae = new ArrayList<>();
    private int[] durations = new int[0];
    private int[] cents = new int[0];
    private boolean durationsEdited;
    private boolean pitchEdited;
    private int selected = -1;

    private MaterialToolbar toolbar;
    private TextInputLayout textField;
    private TextInputEditText textInput;
    private TextView readingView;
    private MaterialButtonToggleGroup tabs;
    private View panelRoll;
    private View panelPhoneme;
    private View panelParams;
    private PianoRollView roll;
    private TextView selectedView;
    private Slider durationSlider;
    private Slider pitchSlider;
    private TextView durationValue;
    private TextView pitchValue;
    private LinearLayout phonemeList;
    private TextView paramsView;
    private TextView statusView;
    private MaterialButton playButton;
    private MaterialButton saveButton;

    private final Runnable statusClear = new Runnable() {
        @Override
        public void run() {
            if (!busy) {
                statusView.setText(R.string.editor_status_ready);
            }
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_utterance_editor);

        settings = SynthSettings.load(this);
        text = value(EXTRA_TEXT);
        reading = value(EXTRA_READING);
        bankId = value(EXTRA_BANK_ID);
        bankName = value(EXTRA_BANK_NAME);
        language = value(EXTRA_LANGUAGE);
        phonemizer = value(EXTRA_PHONEMIZER);
        modelId = value(EXTRA_MODEL_ID);
        initialPitchJson = value(EXTRA_PITCH_JSON);
        durations = getIntent().getIntArrayExtra(EXTRA_DURATIONS);
        if (durations == null) {
            durations = new int[0];
        }
        durationsEdited = getIntent().getBooleanExtra(EXTRA_DURATIONS_EDITED, false);
        if (language.isEmpty()) {
            language = "ja";
        }
        if (phonemizer.isEmpty()) {
            phonemizer = "ja-kana";
        }

        bindViews();
        wireActions();
        textInput.setText(text);
        textInput.setSelection(textInput.getText() == null ? 0 : textInput.getText().length());
        statusView.setText(R.string.editor_status_analyzing);
        setBusy(true);

        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    engine = EngineRuntime.acquire(UtteranceEditorActivity.this);
                    engineAcquired = true;
                    final Analysis analysis = analyzeNow(text.trim());
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            applyAnalysis(analysis, false);
                        }
                    });
                } catch (Throwable error) {
                    fail(error);
                }
            }
        });
    }

    private String value(String key) {
        String value = getIntent().getStringExtra(key);
        return value == null ? "" : value;
    }

    private void bindViews() {
        toolbar = findViewById(R.id.editor_toolbar);
        textField = findViewById(R.id.editor_text_field);
        textInput = findViewById(R.id.editor_text);
        readingView = findViewById(R.id.editor_reading);
        tabs = findViewById(R.id.editor_tabs);
        panelRoll = findViewById(R.id.editor_panel_roll);
        panelPhoneme = findViewById(R.id.editor_panel_phoneme);
        panelParams = findViewById(R.id.editor_panel_params);
        roll = findViewById(R.id.editor_piano_roll);
        selectedView = findViewById(R.id.editor_selected);
        durationSlider = findViewById(R.id.editor_duration_slider);
        pitchSlider = findViewById(R.id.editor_pitch_slider);
        durationValue = findViewById(R.id.editor_duration_value);
        pitchValue = findViewById(R.id.editor_pitch_value);
        phonemeList = findViewById(R.id.editor_phoneme_list);
        paramsView = findViewById(R.id.editor_params);
        statusView = findViewById(R.id.editor_status);
        playButton = findViewById(R.id.editor_play);
        saveButton = findViewById(R.id.editor_save);

        toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        toolbar.setNavigationOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                finish();
            }
        });
    }

    private void wireActions() {
        tabs.addOnButtonCheckedListener(new MaterialButtonToggleGroup.OnButtonCheckedListener() {
            @Override
            public void onButtonChecked(MaterialButtonToggleGroup group, int checkedId, boolean isChecked) {
                if (!isChecked) {
                    return;
                }
                panelRoll.setVisibility(checkedId == R.id.editor_tab_roll ? View.VISIBLE : View.GONE);
                panelPhoneme.setVisibility(checkedId == R.id.editor_tab_phoneme ? View.VISIBLE : View.GONE);
                panelParams.setVisibility(checkedId == R.id.editor_tab_params ? View.VISIBLE : View.GONE);
            }
        });

        roll.setListener(new PianoRollView.Listener() {
            @Override
            public void onSelected(int index) {
                selected = index;
                syncArraysFromRoll();
                updateSelection();
            }

            @Override
            public void onEdited(int index, boolean durationChanged) {
                syncArraysFromRoll();
                if (durationChanged) {
                    durationsEdited = true;
                } else {
                    pitchEdited = true;
                }
                updateSelection();
            }
        });

        durationSlider.addOnChangeListener(new Slider.OnChangeListener() {
            @Override
            public void onValueChange(Slider slider, float value, boolean fromUser) {
                if (updatingSliders || selected < 0 || selected >= morae.size()) {
                    return;
                }
                int ms = Math.max(20, Math.round(value / 10f) * 10);
                durations[selected] = ms;
                morae.get(selected).durationMs = ms;
                durationsEdited = true;
                roll.setData(morae, durations, cents);
                updateLabels();
            }
        });

        pitchSlider.addOnChangeListener(new Slider.OnChangeListener() {
            @Override
            public void onValueChange(Slider slider, float value, boolean fromUser) {
                if (updatingSliders || selected < 0 || selected >= morae.size()) {
                    return;
                }
                EditorMora mora = morae.get(selected);
                if (mora.pause) {
                    return;
                }
                int valueCents = Math.max(-MAX_CENTS, Math.min(MAX_CENTS,
                        Math.round(value / 10f) * 10));
                cents[selected] = valueCents;
                mora.cents = valueCents;
                pitchEdited = true;
                roll.setData(morae, durations, cents);
                updateLabels();
            }
        });

        textInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String value = s == null ? "" : s.toString();
                if (!value.equals(analyzedText) && !busy) {
                    statusView.setText(R.string.editor_status_ready);
                }
            }
        });

        playButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                preview();
            }
        });
        saveButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                saveAndFinish();
            }
        });
        findViewById(R.id.editor_reanalyze).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                confirmReanalyze();
            }
        });
    }

    // ------------------------------------------------------------------
    // 解析与界面同步
    // ------------------------------------------------------------------

    private static final class Analysis {
        String reading;
        final List<EditorMora> morae = new ArrayList<>();
    }

    private Analysis analyzeNow(String text) throws Exception {
        if (engine == null) {
            throw new IllegalStateException("engine is not ready");
        }
        JSONObject request = new JSONObject();
        request.put("text", text);
        request.put("language", language);
        if (!phonemizer.isEmpty()) {
            request.put("phonemizer", phonemizer);
        }
        if (!bankId.isEmpty()) {
            request.put("voicebank_id", bankId);
        }
        JSONObject result = callOk("analyze", request.toString()).getJSONObject("result");
        Analysis analysis = new Analysis();
        analysis.reading = result.optString("reading", "");
        JSONArray array = result.optJSONArray("morae");
        if (array != null) {
            for (int index = 0; index < array.length(); index++) {
                JSONObject item = array.getJSONObject(index);
                analysis.morae.add(new EditorMora(
                        item.optInt("position", index),
                        item.optString("mora", ""),
                        item.optString("consonant", ""),
                        item.optString("vowel", ""),
                        item.optBoolean("pause", false)));
            }
        }
        return analysis;
    }

    private void applyAnalysis(Analysis analysis, boolean reset) {
        List<EditorMora> previous = new ArrayList<>(morae);
        int[] previousDurations = durations.clone();
        int[] previousCents = cents.clone();

        morae.clear();
        morae.addAll(analysis.morae);
        reading = analysis.reading;
        analyzedText = currentText();
        readingView.setText(reading.isEmpty()
                ? getString(R.string.editor_reading_empty)
                : getString(R.string.editor_reading, reading));

        int count = morae.size();
        durations = new int[count];
        cents = new int[count];
        boolean sameNotes = !reset && (previous.size() == count
                || (previous.isEmpty() && previousDurations.length == count));
        for (int index = 0; index < count; index++) {
            morae.get(index).durationMs = morae.get(index).pause ? settings.pause : settings.mora;
        }
        if (sameNotes) {
            for (int index = 0; index < count; index++) {
                if (index < previousDurations.length && previousDurations[index] > 0) {
                    durations[index] = previousDurations[index];
                }
                if (index < previousCents.length) {
                    cents[index] = previousCents[index];
                }
                morae.get(index).durationMs = durations[index];
                morae.get(index).cents = cents[index];
            }
        }
        if (!sameNotes) {
            // 文本变了，手动数据已经失效
            durationsEdited = false;
            pitchEdited = false;
        } else {
            applyInitialPitchIfNeeded();
        }

        selected = count == 0 ? -1 : Math.max(0, Math.min(selected, count - 1));
        roll.setData(morae, durations, cents);
        roll.setSelected(selected);
        rebuildPhonemeList();
        rebuildParams();
        updateSelection();
        statusView.setText(R.string.editor_status_ready);
        setBusy(false);
    }

    /** 初次进入时把保存的 cents 写回（不覆盖已存在的时长）。 */
    private void applyInitialPitchIfNeeded() {
        if (initialPitchJson == null || initialPitchJson.isEmpty() || morae.isEmpty()) {
            return;
        }
        try {
            JSONObject pitch = new JSONObject(initialPitchJson);
            JSONArray points = pitch.optJSONArray("points");
            if (points == null) {
                return;
            }
            for (int index = 0; index < points.length(); index++) {
                JSONObject point = points.getJSONObject(index);
                int position = point.optInt("position", -1);
                if (position >= 0 && position < cents.length) {
                    cents[position] = Math.max(-MAX_CENTS, Math.min(MAX_CENTS,
                            (int) Math.round(point.optDouble("cents", 0))));
                    morae.get(position).cents = cents[position];
                    pitchEdited = true;
                }
            }
        } catch (Exception ignored) {
            // 旧数据损坏时按无手动音高处理
        }
        initialPitchJson = "";
    }

    private void syncArraysFromRoll() {
        durations = roll.copyDurations();
        cents = roll.copyCents();
        if (durations.length == morae.size()) {
            for (int index = 0; index < durations.length; index++) {
                morae.get(index).durationMs = durations[index];
            }
        }
        if (cents.length == morae.size()) {
            for (int index = 0; index < cents.length; index++) {
                morae.get(index).cents = cents[index];
            }
        }
    }

    private void updateSelection() {
        if (selected < 0 || selected >= morae.size()) {
            selectedView.setText(R.string.editor_no_selection);
            durationSlider.setEnabled(false);
            pitchSlider.setEnabled(false);
            durationValue.setText("—");
            pitchValue.setText("—");
            return;
        }
        EditorMora mora = morae.get(selected);
        selectedView.setText(mora.pause
                ? getString(R.string.editor_selected_pause, selected + 1)
                : getString(R.string.editor_selected, selected + 1, mora.text));
        durationSlider.setEnabled(true);
        pitchSlider.setEnabled(!mora.pause);
        durationSlider.setValueTo(mora.pause ? 3000 : 1000);
        updatingSliders = true;
        durationSlider.setValue(Math.max(20, Math.min(mora.pause ? 3000 : 1000,
                durations[selected] > 0 ? durations[selected] : mora.durationMs)));
        pitchSlider.setValue(mora.pause ? 0 : cents[selected]);
        updatingSliders = false;
        updateLabels();
    }

    private void updateLabels() {
        if (selected < 0 || selected >= morae.size()) {
            durationValue.setText("—");
            pitchValue.setText("—");
            return;
        }
        durationValue.setText(String.format(Locale.US, "%d ms", durations[selected]));
        pitchValue.setText(String.format(Locale.US, "%+d ct", cents[selected]));
    }

    private void rebuildPhonemeList() {
        phonemeList.removeAllViews();
        for (int index = 0; index < morae.size(); index++) {
            final int position = index;
            EditorMora mora = morae.get(index);
            TextView row = new TextView(this);
            row.setText(getString(R.string.editor_phoneme_row, index + 1,
                    mora.pause ? "—" : mora.text,
                    mora.pause ? "pause" : mora.consonant,
                    mora.pause ? "" : mora.vowel,
                    durations[index]));
            row.setTextSize(14);
            row.setTextColor(Color.parseColor("#1D1B20"));
            row.setPadding(dp(8), dp(10), dp(8), dp(10));
            row.setBackgroundColor(index == selected ? 0xFFEADDFF : Color.TRANSPARENT);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    selected = position;
                    roll.setSelected(position);
                    rebuildPhonemeList();
                    updateSelection();
                }
            });
            phonemeList.addView(row);
            View divider = new View(this);
            divider.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
            divider.setBackgroundColor(0x22808080);
            phonemeList.addView(divider);
        }
    }

    private void rebuildParams() {
        paramsView.setText(getString(R.string.editor_params,
                bankName, language, phonemizer, morae.size()));
    }

    private void setBusy(boolean value) {
        busy = value;
        playButton.setEnabled(!value);
        saveButton.setEnabled(!value);
    }

    // ------------------------------------------------------------------
    // 试听 / 保存
    // ------------------------------------------------------------------

    private void preview() {
        if (busy) {
            return;
        }
        final String current = currentText();
        if (current.isEmpty()) {
            Toast.makeText(this, R.string.card_waiting, Toast.LENGTH_SHORT).show();
            return;
        }
        setBusy(true);
        statusView.setText(R.string.editor_status_synthesizing);
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!current.equals(analyzedText)) {
                        final Analysis analysis = analyzeNow(current);
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                applyAnalysis(analysis, true);
                                setBusy(true);
                                statusView.setText(R.string.editor_status_synthesizing);
                                worker.execute(new Runnable() {
                                    @Override
                                    public void run() {
                                        synthesizePreview(current);
                                    }
                                });
                            }
                        });
                        return;
                    }
                    synthesizePreview(current);
                } catch (Throwable error) {
                    fail(error);
                }
            }
        });
    }

    private void synthesizePreview(String current) {
        try {
            File output = new File(getCacheDir(), "editor_preview.wav");
            JSONObject request = buildSynthesisRequest(current, output);
            JSONObject result = callOk("synthesize", request.toString()).getJSONObject("result");
            final File wav = new File(result.optString("output_path", output.getAbsolutePath()));
            main.post(new Runnable() {
                @Override
                public void run() {
                    playWav(wav);
                }
            });
        } catch (Throwable error) {
            fail(error);
        }
    }

    private JSONObject buildSynthesisRequest(String current, File output) throws Exception {
        JSONObject request = new JSONObject();
        request.put("text", current);
        if (!reading.isEmpty()) {
            request.put("reading", reading);
        }
        request.put("language", language);
        request.put("phonemizer", phonemizer);
        request.put("voicebank_id", bankId);
        request.put("method", "waveform-synthesis");
        request.put("output_path", output.getAbsolutePath());
        request.put("settings", settings.toJson());
        if (!modelId.isEmpty()) {
            request.put("model_id", modelId);
        }
        if (durationsEdited && durations.length == morae.size()) {
            JSONArray array = new JSONArray();
            for (int duration : durations) {
                array.put(duration);
            }
            request.put("mora_durations_ms", array);
        }
        String pitch = buildPitchJson();
        if (!pitch.isEmpty()) {
            request.put("manual_pitch", new JSONObject(pitch));
        }
        return request;
    }

    private void playWav(File wav) {
        releasePlayer();
        try {
            if (!wav.isFile()) {
                throw new IOException("no audio: " + wav);
            }
            player = new MediaPlayer();
            player.setDataSource(wav.getAbsolutePath());
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mediaPlayer) {
                    releasePlayer();
                    setBusy(false);
                    statusView.setText(R.string.editor_status_ready);
                }
            });
            player.prepare();
            player.start();
            setBusy(false);
            statusView.setText(R.string.editor_status_playing);
        } catch (Exception error) {
            fail(error);
        }
    }

    private void saveAndFinish() {
        if (busy) {
            return;
        }
        final String current = currentText();
        if (current.isEmpty()) {
            textField.setError(getString(R.string.editor_text_required));
            return;
        }
        setBusy(true);
        statusView.setText(R.string.editor_status_analyzing);
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!current.equals(analyzedText)) {
                        final Analysis analysis = analyzeNow(current);
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                applyAnalysis(analysis, true);
                                deliver();
                            }
                        });
                    } else {
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                deliver();
                            }
                        });
                    }
                } catch (Throwable error) {
                    fail(error);
                }
            }
        });
    }

    private void deliver() {
        Intent result = new Intent();
        result.putExtra(EXTRA_TEXT, currentText());
        result.putExtra(EXTRA_READING, reading);
        result.putExtra(EXTRA_DURATIONS, durationsEdited ? durations : new int[0]);
        result.putExtra(EXTRA_DURATIONS_EDITED, durationsEdited);
        result.putExtra(EXTRA_PITCH_JSON, buildPitchJson());
        setResult(RESULT_OK, result);
        finish();
    }

    private String buildPitchJson() {
        if (morae.isEmpty()) {
            return "";
        }
        JSONArray points = new JSONArray();
        boolean any = false;
        for (int index = 0; index < morae.size(); index++) {
            EditorMora mora = morae.get(index);
            if (mora.pause) {
                continue;
            }
            int value = index < cents.length ? cents[index] : 0;
            if (value == 0) {
                continue;
            }
            try {
                JSONObject point = new JSONObject();
                point.put("position", index);
                point.put("mora", mora.text);
                point.put("cents", value);
                points.put(point);
                any = true;
            } catch (Exception ignored) {
                // 忽略单点序列化失败
            }
        }
        if (!any) {
            return "";
        }
        try {
            JSONObject file = new JSONObject();
            file.put("version", 1);
            file.put("reading", reading);
            file.put("mode", "offset");
            file.put("points", points);
            return file.toString();
        } catch (Exception error) {
            return "";
        }
    }

    private void confirmReanalyze() {
        if (busy) {
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.editor_discard_title)
                .setMessage(R.string.editor_discard_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.editor_reanalyze, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        reanalyze();
                    }
                })
                .show();
    }

    private void reanalyze() {
        final String current = currentText();
        if (current.isEmpty()) {
            textField.setError(getString(R.string.editor_text_required));
            return;
        }
        setBusy(true);
        statusView.setText(R.string.editor_status_analyzing);
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final Analysis analysis = analyzeNow(current);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            applyAnalysis(analysis, true);
                        }
                    });
                } catch (Throwable error) {
                    fail(error);
                }
            }
        });
    }

    private String currentText() {
        return textInput.getText() == null ? "" : textInput.getText().toString().trim();
    }

    private JSONObject callOk(String method, String requestJson) throws Exception {
        if (engine == null) {
            throw new IllegalStateException("engine is not ready");
        }
        String raw = EngineRuntime.call(engine, method, requestJson);
        if (raw == null) {
            throw new IllegalStateException(method + ": no response");
        }
        JSONObject envelope = new JSONObject(raw);
        if (!envelope.optBoolean("ok", false)) {
            throw new IllegalStateException(envelope.optString("error", "unknown error"));
        }
        return envelope;
    }

    private void fail(final Throwable error) {
        main.post(new Runnable() {
            @Override
            public void run() {
                setBusy(false);
                statusView.setText(getString(R.string.editor_failed, messageOf(error)));
            }
        });
    }

    private static String messageOf(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isEmpty() ? error.getClass().getSimpleName() : message;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void releasePlayer() {
        if (player != null) {
            try {
                player.stop();
            } catch (Exception ignored) {
            }
            player.release();
            player = null;
        }
    }

    @Override
    protected void onDestroy() {
        releasePlayer();
        worker.shutdownNow();
        engine = null;
        if (engineAcquired) {
            engineAcquired = false;
            EngineRuntime.release();
        }
        main.removeCallbacks(statusClear);
        super.onDestroy();
    }
}
