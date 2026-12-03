package org.utautts.mobile;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;

import java.util.List;
import java.util.Locale;

/**
 * 合成設定画面。エンジン settings テーブルの可視項目のうち、
 * 波形合成（waveform-synthesis）に効く 9 個を操作できる。
 * 値は SharedPreferences に保存し、合成時に settings マップとして送る。
 */
public class SettingsActivity extends AppCompatActivity {

    private SynthSettings settings;
    private AppPrefs appPrefs;

    private MaterialAutoCompleteTextView languageInput;
    private MaterialAutoCompleteTextView ttsBankInput;
    private MaterialSwitch autoScrollSwitch;
    private MaterialSwitch portraitHighlightSwitch;

    private Slider moraSlider;
    private Slider pauseSlider;
    private Slider leadSlider;
    private Slider intonationSlider;
    private MaterialSwitch boundarySwitch;
    private MaterialSwitch stretchSwitch;
    private MaterialSwitch pauseContextSwitch;
    private MaterialSwitch timingWarpSwitch;
    private MaterialSwitch microprosodySwitch;

    private TextView moraValue;
    private TextView pauseValue;
    private TextView leadValue;
    private TextView intonationValue;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        settings = SynthSettings.load(this);
        appPrefs = AppPrefs.load(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View view) {
                finish();
            }
        });

        languageInput = findViewById(R.id.settings_language_input);
        ttsBankInput = findViewById(R.id.settings_tts_bank_input);
        autoScrollSwitch = findViewById(R.id.switch_auto_scroll);
        portraitHighlightSwitch = findViewById(R.id.switch_portrait_highlight);

        String[] languageLabels = {
                getString(R.string.synth_lang_auto),
                getString(R.string.synth_lang_ja),
                getString(R.string.synth_lang_zhja),
                getString(R.string.synth_lang_en),
                getString(R.string.synth_lang_zh),
                getString(R.string.synth_lang_enja)
        };
        languageInput.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, languageLabels));
        int plan = Math.max(0, Math.min(appPrefs.plan, languageLabels.length - 1));
        languageInput.setText(languageLabels[plan], false);
        languageInput.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, android.view.View view,
                                    int position, long id) {
                appPrefs.plan = position;
            }
        });

        setupTtsVoicebank();

        moraSlider = findViewById(R.id.slider_mora);
        pauseSlider = findViewById(R.id.slider_pause);
        leadSlider = findViewById(R.id.slider_lead);
        intonationSlider = findViewById(R.id.slider_intonation);
        boundarySwitch = findViewById(R.id.switch_boundary);
        stretchSwitch = findViewById(R.id.switch_stretch);
        pauseContextSwitch = findViewById(R.id.switch_pause_context);
        timingWarpSwitch = findViewById(R.id.switch_timing_warp);
        microprosodySwitch = findViewById(R.id.switch_microprosody);
        moraValue = findViewById(R.id.value_mora);
        pauseValue = findViewById(R.id.value_pause);
        leadValue = findViewById(R.id.value_lead);
        intonationValue = findViewById(R.id.value_intonation);

        applyValues();

        Slider.OnChangeListener changeListener = new Slider.OnChangeListener() {
            @Override
            public void onValueChange(Slider slider, float value, boolean fromUser) {
                readValues();
                updateLabels();
            }
        };
        moraSlider.addOnChangeListener(changeListener);
        pauseSlider.addOnChangeListener(changeListener);
        leadSlider.addOnChangeListener(changeListener);
        intonationSlider.addOnChangeListener(changeListener);

        findViewById(R.id.button_reset).setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View view) {
                settings.reset();
                applyValues();
                settings.save(SettingsActivity.this);
            }
        });
    }

    /** Android TTS 声库：只列 files/data/voice 下实际存在的目录。 */
    private void setupTtsVoicebank() {
        List<VoicebankCatalog.Bank> catalog = VoicebankCatalog.list(this);
        if (catalog.isEmpty()) {
            ttsBankInput.setText(getString(R.string.settings_tts_empty), false);
            ttsBankInput.setEnabled(false);
        } else {
            String[] labels = new String[catalog.size()];
            for (int index = 0; index < catalog.size(); index++) {
                labels[index] = catalog.get(index).name;
            }
            ttsBankInput.setAdapter(new ArrayAdapter<>(this,
                    android.R.layout.simple_list_item_1, labels));
            int selected = 0;
            if (appPrefs.ttsBankId != null && !appPrefs.ttsBankId.isEmpty()) {
                for (int index = 0; index < catalog.size(); index++) {
                    if (appPrefs.ttsBankId.equals(catalog.get(index).id)) {
                        selected = index;
                        break;
                    }
                }
            }
            ttsBankInput.setText(labels[selected], false);
            appPrefs.ttsBankId = catalog.get(selected).id;
            final List<VoicebankCatalog.Bank> banks = catalog;
            ttsBankInput.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(android.widget.AdapterView<?> parent, android.view.View view,
                                        int position, long id) {
                    appPrefs.ttsBankId = banks.get(position).id;
                    appPrefs.save(SettingsActivity.this);
                }
            });
        }

        findViewById(R.id.button_tts_settings).setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View view) {
                try {
                    startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
                } catch (Exception ignored) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                }
            }
        });
    }

    private void applyValues() {
        moraSlider.setValue(clamp(settings.mora, 20, 1000));
        pauseSlider.setValue(clamp(settings.pause, 0, 3000));
        leadSlider.setValue(clamp(settings.lead, 0, 300));
        intonationSlider.setValue(clamp(settings.intonation, 0, 8));
        boundarySwitch.setChecked(settings.boundary);
        stretchSwitch.setChecked(settings.stretch);
        pauseContextSwitch.setChecked(settings.pauseContext);
        timingWarpSwitch.setChecked(settings.timingWarp);
        microprosodySwitch.setChecked(settings.microprosody);
        autoScrollSwitch.setChecked(appPrefs.autoScroll);
        portraitHighlightSwitch.setChecked(appPrefs.portraitHighlight);
        updateLabels();
    }

    private void readValues() {
        settings.mora = (int) moraSlider.getValue();
        settings.pause = (int) pauseSlider.getValue();
        settings.lead = (int) leadSlider.getValue();
        settings.intonation = intonationSlider.getValue();
        settings.boundary = boundarySwitch.isChecked();
        settings.stretch = stretchSwitch.isChecked();
        settings.pauseContext = pauseContextSwitch.isChecked();
        settings.timingWarp = timingWarpSwitch.isChecked();
        settings.microprosody = microprosodySwitch.isChecked();
    }

    private void updateLabels() {
        moraValue.setText(getString(R.string.settings_ms, settings.mora));
        pauseValue.setText(getString(R.string.settings_ms, settings.pause));
        leadValue.setText(getString(R.string.settings_ms, settings.lead));
        intonationValue.setText(getString(R.string.settings_x,
                String.format(Locale.getDefault(), "%.2f", settings.intonation)));
    }

    @Override
    protected void onPause() {
        super.onPause();
        readValues();
        settings.save(this);
        appPrefs.save(this);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
