package org.utautts.mobile;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * メイン画面。音源の選択・取り込み、テキスト解析、合成、再生、WAV 保存を担当する。
 * エンジン（Go の libutautts.so）呼び出しはすべて単一のワーカースレッド上で直列化する。
 */
public class MainActivity extends AppCompatActivity {
    private static final String ASSET_ZIP = "data.zip";
    private static final String DATA_VERSION = "1";
    private static final String VERSION_MARKER = "data-version.txt";
    private static final int REQUEST_SAVE_WAV = 1001;
    private static final int REQUEST_IMPORT_ZIP = 1002;
    private static final int REQUEST_IMPORT_TREE = 1003;
    private static final int REQUEST_SAVE_USTX = 1004;
    private static final int REQUEST_IMPORT_SINGERS = 1007;

    /** 合成言語の選択肢。0 は自動判定、以降は language / phonemizer の固定組。 */
    private static final String[][] PLANS = {
            {"ja", "ja-kana"},
            {"ja", "ja-kana"},
            {"ja", "ja-zh"},
            {"en", "en-arpasing"},
            {"zh", "zh-cvvc"},
            {"ja", "en-ja"}
    };

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<JSONObject> banks = new ArrayList<>();
    private final List<JSONObject> models = new ArrayList<>();

    private AppPrefs appPrefs;
    private Engine engine;
    private File dataDir;
    private File voiceDir;
    private File outWav;
    private MediaPlayer player;
    private SynthSettings settings;
    private int selectedBank = 0;
    private int selectedPlan = 0;
    private int selectedModel = 0;

    private MaterialToolbar toolbar;
    private TextInputLayout voicebankField;
    private TextInputLayout textField;
    private com.google.android.material.textfield.MaterialAutoCompleteTextView voicebankInput;
    private MaterialAutoCompleteTextView languageInput;
    private MaterialAutoCompleteTextView modelInput;
    private TextInputEditText textInput;
    private android.widget.TextView statusView;
    private MaterialButton analyzeButton;
    private MaterialButton synthButton;
    private MaterialButton saveButton;
    private LinearProgressIndicator progress;
    private MaterialCardView resultCard;
    private android.widget.TextView resultReading;
    private android.widget.TextView resultDuration;
    private android.widget.TextView resultDetail;

    private androidx.appcompat.app.AlertDialog importDialog;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        settings = SynthSettings.load(this);
        appPrefs = AppPrefs.load(this);

        toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setOnMenuItemClickListener(new com.google.android.material.appbar.MaterialToolbar.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                return handleMenu(item);
            }
        });

        voicebankField = findViewById(R.id.voicebank_field);
        voicebankInput = findViewById(R.id.voicebank_input);
        languageInput = findViewById(R.id.language_input);
        modelInput = findViewById(R.id.model_input);
        textField = findViewById(R.id.text_field);
        textInput = findViewById(R.id.text_input);
        statusView = findViewById(R.id.status);
        analyzeButton = findViewById(R.id.button_analyze);
        synthButton = findViewById(R.id.button_synthesize);
        saveButton = findViewById(R.id.button_save);
        progress = findViewById(R.id.progress);
        resultCard = findViewById(R.id.result_card);
        resultReading = findViewById(R.id.result_reading);
        resultDuration = findViewById(R.id.result_duration);
        resultDetail = findViewById(R.id.result_detail);

        findViewById(R.id.button_import).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showImportDialog();
            }
        });
        findViewById(R.id.button_details).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showBankDetails();
            }
        });

        analyzeButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                analyze();
            }
        });
        synthButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                synthesize();
            }
        });
        saveButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                saveWav();
            }
        });

        analyzeButton.setEnabled(false);
        synthButton.setEnabled(false);
        saveButton.setEnabled(false);

        renderPlans();

        textInput.setText(getString(R.string.demo_text));

        worker.execute(new Runnable() {
            @Override
            public void run() {
                initialize();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 設定画面から戻ったときに値を読み直す
        if (settings != null) {
            settings = SynthSettings.load(this);
        }
    }

    private boolean handleMenu(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_chat) {
            startActivity(new Intent(this, ChatActivity.class));
            return true;
        }
        if (id == R.id.action_import) {
            showImportDialog();
            return true;
        }
        if (id == R.id.action_import_singers) {
            pickSingerFolder();
            return true;
        }
        if (id == R.id.action_export_ustx) {
            exportUstx();
            return true;
        }
        if (id == R.id.action_language) {
            showLanguageDialog();
            return true;
        }
        if (id == R.id.action_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        if (id == R.id.action_about) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.app_name)
                    .setMessage(getString(R.string.about_message,
                            versionName(), banks.size()))
                    .setPositiveButton(R.string.close, null)
                    .show();
            return true;
        }
        return false;
    }

    private void showLanguageDialog() {
        final String[] tags = {LocaleUtil.AUTO, LocaleUtil.ZH, LocaleUtil.EN, LocaleUtil.JA};
        String[] labels = {
                getString(R.string.lang_auto),
                getString(R.string.lang_zh),
                getString(R.string.lang_en),
                getString(R.string.lang_ja)
        };
        int checked = 0;
        String current = LocaleUtil.current();
        for (int index = 0; index < tags.length; index++) {
            if (tags[index].equals(current)) {
                checked = index;
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.lang_title)
                .setSingleChoiceItems(labels, checked, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        dialog.dismiss();
                        LocaleUtil.apply(tags[which]);
                        // per-app locale の変更で Activity は自動再生成される
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** 音源データ展開とエンジン起動。 */
    private void initialize() {
        try {
            dataDir = new File(getFilesDir(), "data");
            voiceDir = new File(dataDir, "voice");
            if (!new File(dataDir, VERSION_MARKER).isFile()) {
                setStatus(getString(R.string.status_extract));
                extractAssets();
            }
            setStatus(getString(R.string.status_engine));
            engine = new Engine(buildConfig().toString());
            JSONObject list = callOk("voicebanks", null).getJSONObject("result");
            applyVoicebanks(list);
            applyModels(callOk("models", null).getJSONObject("result"));
            syncExternalSingers();

            main.post(new Runnable() {
                @Override
                public void run() {
                    renderVoicebanks();
                    renderModels();
                    setBusy(false);
                    analyzeButton.setEnabled(!banks.isEmpty());
                    synthButton.setEnabled(!banks.isEmpty());
                    setStatus(getString(R.string.status_ready_voicebank, banks.size()));
                }
            });
        } catch (Throwable error) {
            fail(getString(R.string.status_not_ready), error);
        }
    }

    private JSONObject buildConfig() throws JSONException {
        JSONObject config = new JSONObject();
        config.put("voice_dir", voiceDir.getAbsolutePath());
        config.put("openjtalk_dictionary",
                new File(dataDir, "runtime/open_jtalk_dic_utf_8-1.11").getAbsolutePath());
        config.put("openjtalk_path", new File(getApplicationInfo().nativeLibraryDir,
                "libutautts-openjtalk-engine.so").getAbsolutePath());
        config.put("world_engine_path", new File(getApplicationInfo().nativeLibraryDir,
                "libutautts-world-engine.so").getAbsolutePath());
        JSONArray models = new JSONArray();
        models.put(new File(dataDir, "models").getAbsolutePath());
        config.put("model_directories", models);
        config.put("temp_dir", new File(getCacheDir(), "tmp").getAbsolutePath());
        config.put("cache_dir", getCacheDir().getAbsolutePath());
        return config;
    }

    /** APK 内の data.zip を files/data へ展開する。 */
    private void extractAssets() throws Exception {
        File staging = new File(getFilesDir(), "data.tmp");
        deleteRecursively(staging);
        if (!staging.mkdirs()) {
            throw new IOException("cannot create " + staging);
        }
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(
                getAssets().open(ASSET_ZIP), 1 << 16))) {
            byte[] buffer = new byte[1 << 16];
            ZipEntry entry;
            int files = 0;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (name.contains("..")) {
                    continue;
                }
                File target = new File(staging, name);
                if (entry.isDirectory()) {
                    target.mkdirs();
                    continue;
                }
                File parent = target.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new IOException("mkdirs failed: " + parent);
                }
                try (OutputStream out = new FileOutputStream(target)) {
                    int read;
                    while ((read = zip.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                    }
                }
                files++;
                if (files % 200 == 0) {
                    final int count = files;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            setStatus(getString(R.string.status_extract_count, count, 0));
                        }
                    });
                }
            }
        }
        deleteRecursively(dataDir);
        if (!staging.renameTo(dataDir)) {
            throw new IOException("cannot place data directory");
        }
        try (FileOutputStream marker = new FileOutputStream(new File(dataDir, VERSION_MARKER))) {
            marker.write(DATA_VERSION.getBytes("UTF-8"));
        }
    }

    private void applyVoicebanks(JSONObject result) throws JSONException {
        JSONArray list = result.optJSONArray("voicebanks");
        banks.clear();
        selectedBank = 0;
        if (list == null) {
            return;
        }
        for (int index = 0; index < list.length(); index++) {
            banks.add(list.getJSONObject(index));
        }
    }

    private void renderVoicebanks() {
        if (banks.isEmpty()) {
            voicebankInput.setText(getString(R.string.voicebank_none), false);
            voicebankField.setError(getString(R.string.voicebank_none));
            return;
        }
        voicebankField.setError(null);
        List<String> names = new ArrayList<>();
        for (JSONObject bank : banks) {
            names.add(bank.optString("name", bank.optString("id")));
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, names);
        voicebankInput.setAdapter(adapter);
        voicebankInput.setText(names.get(0), false);
        selectedBank = 0;
        voicebankInput.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                selectedBank = position;
            }
        });
    }

    private String currentBankId() {
        if (banks.isEmpty()) {
            return null;
        }
        int index = Math.max(0, Math.min(selectedBank, banks.size() - 1));
        return banks.get(index).optString("id");
    }

    /** 現在の選択（自動ならテキストから判定）を language / phonemizer の組で返す。 */
    /** 与对话页相同：en-ja 先转 ARPAbet→假名；中文计划关闭自动语调。 */
    private String[] prepareRequest(JSONObject request, String text, String[] plan) throws JSONException {
        if (plan != null && "en-ja".equals(plan[1])) {
            try {
                JSONObject analyze = new JSONObject();
                analyze.put("text", text);
                analyze.put("language", "en");
                analyze.put("phonemizer", "en-arpasing");
                JSONObject result = callOk("analyze", analyze.toString()).getJSONObject("result");
                String kana = EnglishToJapanese.fromArpabet(result.optString("reading", ""));
                if (!kana.isEmpty()) {
                    request.put("reading", kana);
                    request.put("apply_pitch", false);
                    return new String[]{"ja", "ja-kana"};
                }
            } catch (Throwable ignored) {
                return plan;
            }
        }
        if (plan != null && ("ja-zh".equals(plan[1]) || "zh-cvvc".equals(plan[1]))) {
            request.put("apply_pitch", false);
        }
        return plan;
    }

    private String[] currentPlan(String text) {
        if (selectedPlan > 0 && selectedPlan < PLANS.length) {
            return PLANS[selectedPlan];
        }
        if (containsKana(text)) {
            return PLANS[1];
        }
        if (containsHan(text)) {
            return PLANS[2];
        }
        if (containsLatin(text)) {
            return PLANS[3];
        }
        return PLANS[1];
    }

    /** 選択中のモデル ID。モデルが無ければ null（エンジン既定を使う）。 */
    private String currentModelId() {
        if (models.isEmpty()) {
            return null;
        }
        int index = Math.max(0, Math.min(selectedModel, models.size() - 1));
        String id = models.get(index).optString("id");
        return id.isEmpty() ? null : id;
    }

    private void renderPlans() {
        String[] labels = {
                getString(R.string.synth_lang_auto),
                getString(R.string.synth_lang_ja),
                getString(R.string.synth_lang_zhja),
                getString(R.string.synth_lang_en),
                getString(R.string.synth_lang_zh),
                getString(R.string.synth_lang_enja)
        };
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, labels);
        languageInput.setAdapter(adapter);
        // 单句模式沿用设置页的默认合成语言；在这里改也写回默认
        selectedPlan = Math.max(0, Math.min(AppPrefs.load(this).plan, labels.length - 1));
        languageInput.setText(labels[selectedPlan], false);
        languageInput.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                selectedPlan = position;
                AppPrefs prefs = AppPrefs.load(MainActivity.this);
                prefs.plan = position;
                prefs.save(MainActivity.this);
            }
        });
    }

    private void applyModels(JSONObject result) {
        JSONArray list = result.optJSONArray("models");
        models.clear();
        selectedModel = 0;
        if (list == null) {
            return;
        }
        for (int index = 0; index < list.length(); index++) {
            try {
                models.add(list.getJSONObject(index));
            } catch (JSONException ignored) {
                // 壊れた要素は無視する
            }
        }
    }

    private void renderModels() {
        if (models.isEmpty()) {
            modelInput.setText(getString(R.string.model_default), false);
            return;
        }
        List<String> names = new ArrayList<>();
        for (JSONObject model : models) {
            String name = model.optString("name", model.optString("id"));
            names.add(name);
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, names);
        modelInput.setAdapter(adapter);
        modelInput.setText(names.get(0), false);
        selectedModel = 0;
        modelInput.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                selectedModel = position;
            }
        });
    }

    private static boolean containsHan(String text) {
        for (int index = 0; index < text.length(); index++) {
            char c = text.charAt(index);
            if (c >= '\u4E00' && c <= '\u9FFF') {
                return true;
            }
        }
        return false;
    }

    private static boolean containsKana(String text) {
        for (int index = 0; index < text.length(); index++) {
            char c = text.charAt(index);
            if ((c >= '\u3040' && c <= '\u30FF') || (c >= '\uFF66' && c <= '\uFF9D')) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsLatin(String text) {
        for (int index = 0; index < text.length(); index++) {
            char c = text.charAt(index);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) {
                return true;
            }
        }
        return false;
    }

    private void analyze() {
        final String text = textInput.getText() == null ? "" : textInput.getText().toString().trim();
        if (text.isEmpty()) {
            textField.setError(getString(R.string.err_text_required));
            return;
        }
        String bankId = currentBankId();
        if (engine == null || bankId == null) {
            setStatus(getString(R.string.status_not_ready));
            return;
        }
        textField.setError(null);
        setBusy(true);
        setStatus(getString(R.string.processing));
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject request = new JSONObject();
                    String[] plan = currentPlan(text);
                    request.put("text", text);
                    request.put("language", plan[0]);
                    request.put("phonemizer", plan[1]);
                    request.put("voicebank_id", bankId);
                    String modelId = currentModelId();
                    if (modelId != null) {
                        request.put("model_id", modelId);
                    }
                    final JSONObject result = callOk("analyze", request.toString()).getJSONObject("result");
                    final String reading = result.optString("reading", "");
                    final JSONArray morae = result.optJSONArray("morae");
                    final int count = morae == null ? 0 : morae.length();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            showResult(reading, -1, getString(R.string.result_info) + ": " + count + " mora");
                        }
                    });
                } catch (Throwable error) {
                    fail(getString(R.string.err_engine, messageOf(error)), error);
                }
            }
        });
    }

    private void synthesize() {
        final String text = textInput.getText() == null ? "" : textInput.getText().toString().trim();
        if (text.isEmpty()) {
            textField.setError(getString(R.string.err_text_required));
            return;
        }
        final String bankId = currentBankId();
        if (engine == null || bankId == null) {
            setStatus(getString(R.string.status_not_ready));
            return;
        }
        textField.setError(null);
        setBusy(true);
        setStatus(getString(R.string.status_synthesizing));
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final File output = new File(getCacheDir(), "utautts-out.wav");
                    JSONObject request = new JSONObject();
                    String[] plan = currentPlan(text);
                    request.put("text", text);
                    plan = prepareRequest(request, text, plan);
                    request.put("language", plan[0]);
                    request.put("phonemizer", plan[1]);
                    request.put("voicebank_id", bankId);
                    request.put("method", "waveform-synthesis");
                    request.put("output_path", output.getAbsolutePath());
                    request.put("settings", settings.toJson());
                    String modelId = currentModelId();
                    if (modelId != null) {
                        request.put("model_id", modelId);
                    }
                    final JSONObject result = callOk("synthesize", request.toString()).getJSONObject("result");
                    final String path = result.optString("output_path", output.getAbsolutePath());
                    final String reading = result.optString("reading", "");
                    final double durationMs = result.optDouble("duration_ms", 0);
                    final int units = result.optInt("unit_count", 0);
                    final int sampleRate = result.optInt("sample_rate", 0);
                    outWav = new File(path);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            saveButton.setEnabled(outWav.isFile());
                            showResult(reading, durationMs,
                                    String.format(Locale.getDefault(), "%d Hz · %d units", sampleRate, units));
                            setStatus(getString(R.string.status_ready_voicebank, banks.size()));
                            play(outWav);
                        }
                    });
                } catch (Throwable error) {
                    fail(getString(R.string.err_engine, messageOf(error)), error);
                }
            }
        });
    }

    private void showResult(String reading, double durationMs, String detail) {
        resultCard.setVisibility(View.VISIBLE);
        resultReading.setText(getString(R.string.result_reading) + ": " + reading);
        if (durationMs >= 0) {
            resultDuration.setText(getString(R.string.result_duration) + ": "
                    + String.format(Locale.getDefault(), "%.2f s", durationMs / 1000.0));
        } else {
            resultDuration.setText("");
        }
        resultDetail.setText(detail == null ? "" : detail);
    }

    private void play(File file) {
        try {
            if (player != null) {
                player.release();
                player = null;
            }
            player = new MediaPlayer();
            player.setDataSource(file.getAbsolutePath());
            player.prepare();
            player.start();
        } catch (Exception error) {
            Toast.makeText(this, messageOf(error), Toast.LENGTH_LONG).show();
        }
    }

    private void saveWav() {
        if (outWav == null || !outWav.isFile()) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/wav");
        intent.putExtra(Intent.EXTRA_TITLE, "utautts.wav");
        startActivityForResult(intent, REQUEST_SAVE_WAV);
    }

    /** 現在の入力から USTX（OpenUtau プロジェクト）を書き出す。 */
    private void exportUstx() {
        final String text = textInput.getText() == null ? "" : textInput.getText().toString().trim();
        if (text.isEmpty()) {
            textField.setError(getString(R.string.err_text_required));
            return;
        }
        if (engine == null || currentBankId() == null) {
            setStatus(getString(R.string.status_not_ready));
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE, "utautts.ustx");
        startActivityForResult(intent, REQUEST_SAVE_USTX);
    }

    private void writeUstx(final Uri target) {
        final String text = textInput.getText() == null ? "" : textInput.getText().toString().trim();
        final String bankId = currentBankId();
        if (text.isEmpty() || bankId == null || engine == null) {
            return;
        }
        setBusy(true);
        setStatus(getString(R.string.processing));
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    File temp = new File(getCacheDir(), "utautts.ustx");
                    JSONObject request = new JSONObject();
                    request.put("output_path", temp.getAbsolutePath());
                    String[] plan = currentPlan(text);
                    JSONObject placeholder = new JSONObject();
                    plan = prepareRequest(placeholder, text, plan);
                    JSONObject utterance = new JSONObject();
                    utterance.put("text", text);
                    utterance.put("voicebank_id", bankId);
                    utterance.put("tone", "C4");
                    utterance.put("language", plan[0]);
                    utterance.put("phonemizer", plan[1]);
                    utterance.put("method", "waveform-synthesis");
                    String reading = placeholder.optString("reading", "");
                    if (!reading.isEmpty()) {
                        utterance.put("reading", reading);
                    }
                    String modelId = currentModelId();
                    if (modelId != null) {
                        utterance.put("model_id", modelId);
                    }
                    utterance.put("mora_duration_ms", settings.mora);
                    utterance.put("pause_duration_ms", settings.pause);
                    utterance.put("intonation", settings.intonation);
                    boolean foreign = "ja-zh".equals(plan[1]) || "zh-cvvc".equals(plan[1])
                            || "en-ja".equals(plan[1]);
                    utterance.put("apply_pitch", !foreign);
                    JSONObject analyzeRequest = new JSONObject();
                    analyzeRequest.put("text", reading.isEmpty() ? text : reading);
                    analyzeRequest.put("language", plan[0]);
                    analyzeRequest.put("phonemizer", plan[1]);
                    analyzeRequest.put("voicebank_id", bankId);
                    JSONObject analyzed = callOk("analyze", analyzeRequest.toString())
                            .getJSONObject("result");
                    JSONObject cache = new JSONObject();
                    cache.put("reading", analyzed.optString("reading", reading));
                    JSONArray morae = analyzed.optJSONArray("morae");
                    cache.put("morae", morae == null ? new JSONArray() : morae);
                    utterance.put("analysis_cache", cache);
                    JSONObject project = new JSONObject();
                    project.put("format", "utautts-project");
                    project.put("format_version", 8);
                    JSONArray utterances = new JSONArray();
                    utterances.put(utterance);
                    project.put("utterances", utterances);
                    request.put("project", project);
                    callOk("exportUstx", request.toString());
                    try (InputStream input = new FileInputStream(temp);
                         OutputStream output = getContentResolver().openOutputStream(target)) {
                        if (output == null) {
                            throw new IOException("cannot open destination");
                        }
                        byte[] buffer = new byte[1 << 16];
                        int read;
                        while ((read = input.read(buffer)) > 0) {
                            output.write(buffer, 0, read);
                        }
                    }
                    final String name = displayName(target, "utautts.ustx");
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            setBusy(false);
                            setStatus(getString(R.string.msg_exported, name));
                            Toast.makeText(MainActivity.this,
                                    getString(R.string.msg_exported, name), Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (Throwable error) {
                    fail(getString(R.string.err_export, messageOf(error)), error);
                }
            }
        });
    }

    private void showImportDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.import_title)
                .setMessage(R.string.notice_import_hint)
                .setPositiveButton(R.string.import_zip, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("*/*");
                        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                                "application/zip", "application/x-zip-compressed", "application/octet-stream"
                        });
                        startActivityForResult(intent, REQUEST_IMPORT_ZIP);
                    }
                })
                .setNeutralButton(R.string.import_folder, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                        startActivityForResult(intent, REQUEST_IMPORT_TREE);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void pickSingerFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_IMPORT_SINGERS);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, messageOf(error), Toast.LENGTH_LONG).show();
        }
    }

    private void startImportSingers(final Uri uri) {
        if (engine == null) {
            setStatus(getString(R.string.status_not_ready));
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        appPrefs.externalSingerUri = uri.toString();
        appPrefs.save(this);
        showImportProgress();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<String> imported = VoicebankInstaller.importSingerTree(
                            MainActivity.this, uri, voiceDir, new VoicebankInstaller.Progress() {
                                @Override
                                public void onProgress(int percent, String label) {
                                    updateImportProgress(percent, label);
                                }
                            });
                    refreshAfterSingerImport(imported.size());
                } catch (Throwable error) {
                    failImport(error);
                }
            }
        });
    }

    private void refreshAfterSingerImport(int count) throws Throwable {
        JSONObject list = callOk("reloadVoicebanks", null).getJSONObject("result");
        applyVoicebanks(list);
        main.post(new Runnable() {
            @Override
            public void run() {
                dismissImportProgress();
                renderVoicebanks();
                analyzeButton.setEnabled(!banks.isEmpty());
                synthButton.setEnabled(!banks.isEmpty());
                Toast.makeText(MainActivity.this,
                        getString(R.string.import_singers_done, count),
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void syncExternalSingers() {
        if (appPrefs == null || appPrefs.externalSingerUri == null
                || appPrefs.externalSingerUri.isEmpty()) {
            return;
        }
        try {
            Uri uri = Uri.parse(appPrefs.externalSingerUri);
            List<String> imported = VoicebankInstaller.importSingerTree(
                    this, uri, voiceDir, null);
            if (!imported.isEmpty()) {
                JSONObject list = callOk("reloadVoicebanks", null).getJSONObject("result");
                applyVoicebanks(list);
            }
        } catch (Throwable ignored) {
        }
    }

    private void startImportZip(final Uri uri) {
        if (engine == null) {
            setStatus(getString(R.string.status_not_ready));
            return;
        }
        VoicebankEncodingDialog.show(this, uri, new VoicebankEncodingDialog.Callback() {
            @Override
            public void onChosen(VoicebankInstaller.Encoding fileName,
                                 VoicebankInstaller.Encoding text) {
                installZipWithEncoding(uri, fileName, text);
            }
        });
    }

    /** 与对话页相同：ZIP 在 Java 侧按用户选择的编码解压。 */
    private void installZipWithEncoding(final Uri uri,
                                        final VoicebankInstaller.Encoding fileName,
                                        final VoicebankInstaller.Encoding text) {
        showImportProgress();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String installed = VoicebankInstaller.installArchive(
                            MainActivity.this, uri, voiceDir, fileName, text,
                            new VoicebankInstaller.Progress() {
                                @Override
                                public void onProgress(int percent, String label) {
                                    updateImportProgress(percent, label);
                                }
                            });
                    refreshAfterImport(installed);
                } catch (Throwable error) {
                    failImport(error);
                }
            }
        });
    }

    private void startImportTree(final Uri uri) {
        if (engine == null) {
            setStatus(getString(R.string.status_not_ready));
            return;
        }
        showImportProgress();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String installed = VoicebankInstaller.copyTree(MainActivity.this, uri, voiceDir,
                            new VoicebankInstaller.Progress() {
                                @Override
                                public void onProgress(int percent, String label) {
                                    updateImportProgress(percent, label);
                                }
                            });
                    refreshAfterImport(installed);
                } catch (Throwable error) {
                    failImport(error);
                }
            }
        });
    }

    private void refreshAfterImport(String installed) throws Throwable {
        JSONObject list = callOk("reloadVoicebanks", null).getJSONObject("result");
        applyVoicebanks(list);
        final String name = installed == null ? "" : installed;
        main.post(new Runnable() {
            @Override
            public void run() {
                dismissImportProgress();
                renderVoicebanks();
                analyzeButton.setEnabled(!banks.isEmpty());
                synthButton.setEnabled(!banks.isEmpty());
                setStatus(getString(R.string.import_done, name));
                Toast.makeText(MainActivity.this, getString(R.string.import_done, name), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showImportProgress() {
        LinearProgressIndicator indicator = new LinearProgressIndicator(this);
        indicator.setIndeterminate(true);
        indicator.setMax(100);
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        FrameLayout container = new FrameLayout(this);
        container.setPadding(padding, padding / 2, padding, 0);
        container.addView(indicator, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        importDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.importing)
                .setMessage(R.string.notice_import_hint)
                .setView(container)
                .setCancelable(false)
                .create();
        importDialog.show();
    }

    private void updateImportProgress(int percent, String label) {
        if (importDialog == null) {
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                if (importDialog != null && importDialog.isShowing()) {
                    importDialog.setTitle(getString(R.string.import_installing_name, label));
                }
            }
        });
    }

    private void dismissImportProgress() {
        if (importDialog != null) {
            importDialog.dismiss();
            importDialog = null;
        }
    }

    private void failImport(Throwable error) {
        main.post(new Runnable() {
            @Override
            public void run() {
                dismissImportProgress();
                setBusy(false);
                new MaterialAlertDialogBuilder(MainActivity.this)
                        .setTitle(R.string.import_title)
                        .setMessage(getString(R.string.import_failed, messageOf(error)))
                        .setPositiveButton(R.string.close, null)
                        .show();
            }
        });
    }

    private void showBankDetails() {
        if (banks.isEmpty()) {
            Toast.makeText(this, R.string.voicebank_none, Toast.LENGTH_SHORT).show();
            return;
        }
        JSONObject bank = banks.get(Math.max(0, Math.min(selectedBank, banks.size() - 1)));
        int aliases = 0;
        JSONObject aliasCounts = bank.optJSONObject("alias_counts");
        if (aliasCounts != null) {
            Iterator<String> keys = aliasCounts.keys();
            while (keys.hasNext()) {
                aliases += aliasCounts.optInt(keys.next());
            }
        }
        String kind = bank.optString("kind", "");
        StringBuilder builder = new StringBuilder();
        builder.append(getString(R.string.detail_name)).append(": ")
                .append(bank.optString("name", "")).append('\n');
        if (!kind.isEmpty()) {
            builder.append(getString(R.string.detail_kind)).append(": ").append(kind).append('\n');
        }
        builder.append(getString(R.string.detail_oto)).append(": ")
                .append(bank.optInt("oto_file_count", 0)).append('\n');
        builder.append(getString(R.string.detail_phonemes)).append(": ")
                .append(bank.optInt("phoneme_count", 0)).append('\n');
        builder.append(getString(R.string.detail_aliases)).append(": ").append(aliases).append('\n');
        builder.append(getString(R.string.detail_path)).append(": ")
                .append(bank.optString("path", ""));
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.detail_title)
                .setMessage(builder.toString())
                .setPositiveButton(R.string.close, null)
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null) {
            return;
        }
        final Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        if (requestCode == REQUEST_SAVE_WAV) {
            copyWav(uri);
        } else if (requestCode == REQUEST_IMPORT_ZIP) {
            startImportZip(uri);
        } else if (requestCode == REQUEST_IMPORT_TREE) {
            startImportTree(uri);
        } else if (requestCode == REQUEST_IMPORT_SINGERS) {
            startImportSingers(uri);
        } else if (requestCode == REQUEST_SAVE_USTX) {
            writeUstx(uri);
        }
    }

    private void copyWav(final Uri target) {
        if (outWav == null) {
            return;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try (InputStream input = new FileInputStream(outWav);
                     OutputStream output = getContentResolver().openOutputStream(target)) {
                    if (output == null) {
                        throw new IOException("cannot open destination");
                    }
                    byte[] buffer = new byte[1 << 16];
                    int read;
                    while ((read = input.read(buffer)) > 0) {
                        output.write(buffer, 0, read);
                    }
                    final String name = displayName(target);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    getString(R.string.msg_saved, name), Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (Throwable error) {
                    fail(getString(R.string.err_save, messageOf(error)), error);
                }
            }
        });
    }

    private String displayName(Uri uri) {
        return displayName(uri, "utautts.wav");
    }

    private String displayName(Uri uri, String fallback) {
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        } catch (Exception ignored) {
            // fall through
        }
        return fallback;
    }

    /** エンベロープ {"ok":..,"result":..} を検査し、ok なら JSON 全体を返す。 */
    private JSONObject callOk(String method, String requestJson) throws JSONException {
        if (engine == null) {
            throw new IllegalStateException("engine is not ready");
        }
        String raw = engine.call(method, requestJson);
        if (raw == null) {
            throw new JSONException(method + ": no response");
        }
        JSONObject envelope = new JSONObject(raw);
        if (!envelope.optBoolean("ok", false)) {
            throw new IllegalStateException(envelope.optString("error", "unknown error"));
        }
        return envelope;
    }

    private void setBusy(boolean busy) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        analyzeButton.setEnabled(!busy && !banks.isEmpty());
        synthButton.setEnabled(!busy && !banks.isEmpty());
        saveButton.setEnabled(!busy && outWav != null && outWav.isFile());
    }

    private void setStatus(final String text) {
        main.post(new Runnable() {
            @Override
            public void run() {
                statusView.setText(text);
            }
        });
    }

    private void fail(final String title, final Throwable error) {
        main.post(new Runnable() {
            @Override
            public void run() {
                setBusy(false);
                statusView.setText(title);
                String detail = messageOf(error);
                String message = title.contains(detail) ? title : title + "\n\n" + detail;
                new MaterialAlertDialogBuilder(MainActivity.this)
                        .setTitle(R.string.app_name)
                        .setMessage(message)
                        .setPositiveButton(R.string.close, null)
                        .show();
            }
        });
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String messageOf(Throwable error) {
        String message = error.getMessage();
        return message == null ? error.toString() : message;
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) {
            player.release();
            player = null;
        }
        dismissImportProgress();
        final Engine closing = engine;
        engine = null;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                if (closing != null) {
                    closing.close();
                }
            }
        });
    }
}
