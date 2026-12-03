package org.utautts.mobile;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.NestedScrollView;
import androidx.core.widget.TextViewCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 对话式主界面。
 *
 * 交互与桌面版/OpenUtau 的「角色在前、文字逐句唱」思路一致：
 * - 输入一段话后自动断句，每句单独一个气泡、单独一次合成，按顺序播放；
 * - 背景显示当前声库的立绘，朗读时提亮，读完恢复半透明；
 * - 点击已朗读过的气泡可以重播该句。
 *
 * 引擎调用仍然全部串行在单线程 worker 上（与 MainActivity 相同），
 * 避免 Go 侧同时进入两次合成。
 */
public class ChatActivity extends AppCompatActivity {
    private static final int REQUEST_IMPORT_ZIP = 1002;
    private static final int REQUEST_IMPORT_TREE = 1003;
    private static final int REQUEST_EDIT_UTTERANCE = 1004;
    private static final int REQUEST_EXPORT_AUDIO = 1005;
    private static final int REQUEST_EXPORT_USTX = 1006;
    private static final int REQUEST_IMPORT_SINGERS = 1007;
    /** 合并导出时，句间留白，避免两句粘连。 */
    private static final int EXPORT_GAP_MS = 160;

    /** 合成语言候选：0 自动，其余固定 language / phonemizer。 */
    private static final String[][] PLANS = {
            {"ja", "ja-kana"},
            {"ja", "ja-kana"},
            {"ja", "ja-zh"},
            {"en", "en-arpasing"},
            {"zh", "zh-cvvc"},
            // OpenUtau ENtoJA：先用 en-arpasing 得到 ARPAbet，再转假名交给 ja-kana
            {"ja", "en-ja"}
    };

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<JSONObject> banks = new ArrayList<>();
    private final List<JSONObject> models = new ArrayList<>();
    /** 待朗读队列；每项对应界面上的一个朗读气泡。 */
    private final List<Card> queue = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();

    private Engine engine;
    private boolean engineAcquired;
    private File dataDir;
    private File voiceDir;
    private File chatAudioDir;
    private MediaPlayer player;
    private SynthSettings settings;

    private AppPrefs appPrefs;
    private int selectedBank = 0;
    private int selectedPlan = 0;
    private int selectedModel = 0;
    private int cardSequence = 0;
    private boolean running = false;
    /** onPause 后合成结果仍会回到主线程，此时不应再起播。 */
    private boolean paused = false;
    private Card current;
    private Card editingCard;
    private boolean exporting;
    private File pendingExportFile;
    private String pendingExportName = "utautts.wav";
    private File pendingUstxFile;
    private String pendingUstxName = "utautts.ustx";
    /** 立绘缓存：对话里可能有多条消息属于不同声库，切换时不能每次重新解码大图。 */
    private final Map<Integer, PortraitEntry> portraits = new LinkedHashMap<>();
    /** 卡片头像用的小图（按声库下标缓存，避免每次切声库都解码大图）。 */
    private final Map<Integer, Bitmap> avatars = new LinkedHashMap<>();
    private int portraitShown = -1;
    /** 立绘待机 / 朗读时的透明度，来自 character.yaml 的 portrait_opacity。 */
    private float portraitIdleAlpha = 0.35f;
    private float portraitActiveAlpha = PortraitConfig.DEFAULT_OPACITY;

    private MaterialToolbar toolbar;
    private ImageView portrait;
    private TextView portraitLabel;
    private TextInputLayout voicebankField;
    private TextInputLayout chatField;
    private MaterialAutoCompleteTextView voicebankInput;
    private TextInputEditText chatInput;
    private TextView statusView;
    private LinearLayout chatContainer;
    private NestedScrollView chatScroll;
    private LinearProgressIndicator progress;
    private MaterialButton sendButton;
    private MaterialButton stopButton;
    private AlertDialog importDialog;

    /**
     * 原版 EditorContent 里的一张 utterance 卡片：
     * 头像、可编辑正文、这张卡片自己的声库，以及逐句合成/朗读所需的状态。
     */
    private static final class Card {
        final int id;
        String text;
        String bankId;
        String bankName;
        int bankIndex;
        String reading = "";
        int[] moraDurations = new int[0];
        String manualPitchJson = "";
        final View root;
        final TextInputEditText body;
        final TextView status;
        final ImageView avatar;
        final MaterialAutoCompleteTextView bankInput;
        final MaterialButton play;
        final ImageButton menu;
        final List<String> sentences = new ArrayList<>();
        int sentenceIndex;
        File currentWav;
        boolean dirty;
        boolean syncing;
        /** 编辑正文/切换声库时自增，旧合成结果回来时据此丢弃。 */
        int revision;

        Card(int id, String text, String bankId, String bankName, int bankIndex,
             View root, TextInputEditText body, TextView status, ImageView avatar,
             MaterialAutoCompleteTextView bankInput, MaterialButton play, ImageButton menu) {
            this.id = id;
            this.text = text;
            this.bankId = bankId;
            this.bankName = bankName;
            this.bankIndex = bankIndex;
            this.root = root;
            this.body = body;
            this.status = status;
            this.avatar = avatar;
            this.bankInput = bankInput;
            this.play = play;
            this.menu = menu;
        }
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        settings = SynthSettings.load(this);
        appPrefs = AppPrefs.load(this);
        selectedPlan = clampPlan(appPrefs.plan);

        toolbar = findViewById(R.id.toolbar);
        // 不用 supportActionBar 包一层，避免 XML app:menu 被 ActionBar 接管后不显示溢出按钮
        toolbar.inflateMenu(R.menu.chat_menu);
        toolbar.setOnMenuItemClickListener(new MaterialToolbar.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                return handleMenu(item);
            }
        });

        portrait = findViewById(R.id.portrait);
        portraitLabel = findViewById(R.id.portrait_label);
        voicebankField = findViewById(R.id.voicebank_field);
        voicebankInput = findViewById(R.id.voicebank_input);
        chatField = findViewById(R.id.chat_field);
        chatInput = findViewById(R.id.chat_input);
        statusView = findViewById(R.id.status);
        chatContainer = findViewById(R.id.chat_container);
        chatScroll = findViewById(R.id.chat_scroll);
        progress = findViewById(R.id.progress);
        sendButton = findViewById(R.id.button_send);
        stopButton = findViewById(R.id.button_stop);

        sendButton.setEnabled(false);
        sendButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                submit();
            }
        });
        stopButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                stopConversation();
            }
        });

        refreshMenuTitles();
        showIntro();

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
        paused = false;
        if (settings != null) {
            settings = SynthSettings.load(this);
        }
        // 设置页可能改了默认合成语言 / 滚动 / 立绘；返回对话页立即生效
        appPrefs = AppPrefs.load(this);
        selectedPlan = clampPlan(appPrefs.plan);
        refreshMenuTitles();
    }

    private boolean handleMenu(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_import) {
            showImportDialog();
            return true;
        }
        if (id == R.id.action_import_singers) {
            pickSingerFolder();
            return true;
        }
        if (id == R.id.action_clear_chat) {
            clearConversation();
            return true;
        }
        if (id == R.id.action_synth_language) {
            showPlanDialog();
            return true;
        }
        if (id == R.id.action_model) {
            showModelDialog();
            return true;
        }
        if (id == R.id.action_language) {
            showLanguageDialog();
            return true;
        }
        if (id == R.id.action_export_audio) {
            exportConversationAudio();
            return true;
        }
        if (id == R.id.action_export_ustx) {
            exportConversationUstx();
            return true;
        }
        if (id == R.id.action_play_all) {
            playAllCards();
            return true;
        }
        if (id == R.id.action_single) {
            startActivity(new Intent(this, MainActivity.class));
            return true;
        }
        if (id == R.id.action_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        if (id == R.id.action_about) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.app_name)
                    .setMessage(getString(R.string.about_message, versionName(), banks.size()))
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
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ------------------------------------------------------------------
    // 初始化：资源解压 + 引擎启动（沿用单句模式的配置）
    // ------------------------------------------------------------------

    private void initialize() {
        try {
            dataDir = EngineRuntime.dataDir(this);
            voiceDir = EngineRuntime.voiceDir(this);
            chatAudioDir = new File(getCacheDir(), "chat");
            if (!chatAudioDir.isDirectory() && !chatAudioDir.mkdirs()) {
                throw new IOException("cannot create " + chatAudioDir);
            }
            if (!EngineRuntime.isReady(this)) {
                setStatus(getString(R.string.status_extract));
                EngineRuntime.ensureData(this, new EngineRuntime.Listener() {
                    @Override
                    public void onFiles(final int count) {
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                setStatus(getString(R.string.status_extract_count, count, 0));
                            }
                        });
                    }
                });
            }
            setStatus(getString(R.string.status_engine));
            engine = EngineRuntime.acquire(this);
            engineAcquired = true;
            JSONObject list = callOk("voicebanks", null).getJSONObject("result");
            applyVoicebanks(list);
            applyModels(callOk("models", null).getJSONObject("result"));
            syncExternalSingers();

            main.post(new Runnable() {
                @Override
                public void run() {
                    restoreSelectedModel();
                    renderVoicebanks();
                    refreshMenuTitles();
                    sendButton.setEnabled(!banks.isEmpty());
                    setStatus(getString(R.string.status_ready_voicebank, banks.size()));
                    updatePortrait();
                }
            });
        } catch (Throwable error) {
            fail(getString(R.string.status_not_ready), error);
        }
    }

    // ------------------------------------------------------------------
    // 对话交互
    // ------------------------------------------------------------------

    private void showIntro() {
        TextView hint = new TextView(this);
        hint.setText(R.string.chat_empty);
        TextViewCompat.setTextAppearance(hint,
                com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        hint.setTextColor(getColorAttr(android.R.attr.textColorSecondary));
        hint.setGravity(Gravity.CENTER);
        int padding = dp(16);
        hint.setPadding(padding, padding, padding, padding);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chatContainer.addView(hint, params);
    }

    private void submit() {
        String raw = chatInput.getText() == null ? "" : chatInput.getText().toString().trim();
        if (raw.isEmpty()) {
            chatField.setError(getString(R.string.err_text_required));
            return;
        }
        if (engine == null || banks.isEmpty()) {
            setStatus(getString(R.string.status_not_ready));
            return;
        }
        // 新消息使用的声库：顶部下拉决定，之后这张卡片可以在卡片头里单独换
        int bankIndex = Math.max(0, Math.min(selectedBank, banks.size() - 1));
        JSONObject bank = banks.get(bankIndex);
        String bankId = bank.optString("id");
        String bankName = bank.optString("name", bankId);
        if (bankId == null || bankId.isEmpty()) {
            setStatus(getString(R.string.status_not_ready));
            return;
        }

        chatField.setError(null);
        chatInput.setText("");
        if (cards.isEmpty()) {
            chatContainer.removeAllViews();
        }
        Card card = addCard(raw, bankIndex);
        if (card == null) {
            return;
        }
        queue.add(card);
        scrollToBottom();
        startNext();
    }

    /** 创建一张原版风格的 utterance 卡片，正文可编辑、声库可单独切换。 */
    private Card addCard(String text, int bankIndex) {
        if (bankIndex < 0 || bankIndex >= banks.size()) {
            return null;
        }
        JSONObject bank = banks.get(bankIndex);
        String bankId = bank.optString("id");
        String bankName = bank.optString("name", bankId);

        View root = getLayoutInflater().inflate(R.layout.item_chat_card, chatContainer, false);
        TextInputEditText body = root.findViewById(R.id.card_text);
        TextView status = root.findViewById(R.id.card_status);
        ImageView avatar = root.findViewById(R.id.card_avatar);
        MaterialAutoCompleteTextView bankInput = root.findViewById(R.id.card_bank_input);
        MaterialButton play = root.findViewById(R.id.card_play);
        ImageButton menu = root.findViewById(R.id.card_menu);

        final Card card = new Card(++cardSequence, text, bankId, bankName, bankIndex,
                root, body, status, avatar, bankInput, play, menu);

        // 先设文本再加监听，避免初始化本身被当成“用户修改”
        body.setText(text);
        status.setText(R.string.card_waiting);

        List<String> names = new ArrayList<>();
        for (JSONObject item : banks) {
            names.add(item.optString("name", item.optString("id")));
        }
        bankInput.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, names));
        bankInput.setText(bankName, false);
        bankInput.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= banks.size()) {
                    return;
                }
                JSONObject selected = banks.get(position);
                card.bankIndex = position;
                card.bankId = selected.optString("id");
                card.bankName = selected.optString("name", card.bankId);
                card.revision++;
                card.dirty = true;
                applyCardAvatar(card);
                if (!card.syncing) {
                    card.status.setText(R.string.card_edited);
                }
            }
        });

        body.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable editable) {
                String value = editable == null ? "" : editable.toString();
                if (value.equals(card.text)) {
                    return;
                }
                card.text = value;
                // 手动改正文后，旧读音/逐 mora 时长/音高点位全部失效
                card.reading = "";
                card.moraDurations = new int[0];
                card.manualPitchJson = "";
                card.revision++;
                card.dirty = true;
                if (!card.syncing) {
                    card.status.setText(value.trim().isEmpty()
                            ? R.string.card_waiting : R.string.card_edited);
                }
            }
        });

        play.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                replayCard(card);
            }
        });
        menu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showCardMenu(card);
            }
        });
        avatar.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View view) {
                openEditor(card);
                return true;
            }
        });

        cards.add(card);
        chatContainer.addView(root);
        applyCardAvatar(card);
        return card;
    }

    private void applyCardAvatar(Card card) {
        Bitmap bitmap = avatars.get(card.bankIndex);
        if (bitmap == null && card.bankIndex >= 0 && card.bankIndex < banks.size()) {
            PortraitConfig config = PortraitConfig.load(bankDirectory(banks.get(card.bankIndex)));
            if (config.icon != null) {
                bitmap = decodeSampled(config.icon, dp(96));
                if (bitmap != null) {
                    avatars.put(card.bankIndex, bitmap);
                }
            }
        }
        if (bitmap == null) {
            card.avatar.setImageResource(R.drawable.ic_person);
        } else {
            card.avatar.setImageBitmap(bitmap);
        }
    }

    /** 卡片右上角的二级菜单：重读 / 上移 / 下移 / 删除。 */
    private void showCardMenu(final Card card) {
        PopupMenu popup = new PopupMenu(this, card.menu);
        popup.getMenu().add(0, 5, 0, R.string.card_menu_edit);
        popup.getMenu().add(0, 1, 1, R.string.card_replay);
        popup.getMenu().add(0, 2, 2, R.string.card_move_up);
        popup.getMenu().add(0, 3, 3, R.string.card_move_down);
        popup.getMenu().add(0, 4, 4, R.string.card_delete);
        popup.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(android.view.MenuItem item) {
                switch (item.getItemId()) {
                    case 1:
                        replayCard(card);
                        return true;
                    case 2:
                        moveCard(card, -1);
                        return true;
                    case 3:
                        moveCard(card, 1);
                        return true;
                    case 4:
                        deleteCard(card);
                        return true;
                    default:
                        return false;
                }
            }
        });
        popup.show();
    }

    private void moveCard(Card card, int delta) {
        if (running) {
            Toast.makeText(this, R.string.card_busy, Toast.LENGTH_SHORT).show();
            return;
        }
        int from = cards.indexOf(card);
        int to = from + delta;
        if (from < 0 || to < 0 || to >= cards.size()) {
            return;
        }
        cards.remove(from);
        cards.add(to, card);
        // 视图顺序与数据顺序保持一致
        for (Card item : cards) {
            chatContainer.removeView(item.root);
        }
        for (Card item : cards) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = dp(8);
            chatContainer.addView(item.root, params);
        }
        scrollToBottom();
    }

    private void deleteCard(Card card) {
        int index = cards.indexOf(card);
        if (index < 0) {
            return;
        }
        cards.remove(index);
        queue.remove(card);
        chatContainer.removeView(card.root);
        if (card == current) {
            card.revision++;
            releasePlayer();
            current = null;
            running = false;
            if (queue.isEmpty()) {
                finishConversation();
            } else {
                startNext();
            }
        }
        if (cards.isEmpty()) {
            chatContainer.removeAllViews();
            showIntro();
        }
    }

    private void startNext() {
        if (queue.isEmpty()) {
            finishConversation();
            return;
        }
        Card card = queue.remove(0);
        beginCard(card);
    }

    /** 从第一句开始重新合成一张卡片。 */
    private void beginCard(final Card card) {
        if (card.text == null || card.text.trim().isEmpty()) {
            startNext();
            return;
        }
        current = card;
        running = true;
        sendButton.setEnabled(false);
        stopButton.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
        card.sentences.clear();
        if (card.manualPitchJson != null && !card.manualPitchJson.isEmpty()
                || card.moraDurations != null && card.moraDurations.length > 0) {
            // 编辑过音高/时长的卡片必须整句合成，手动点的位置才对得上
            card.sentences.add(card.text);
        } else {
            card.sentences.addAll(SentenceSplitter.split(card.text));
        }
        card.sentenceIndex = 0;
        card.syncing = true;
        card.dirty = false;
        card.status.setText(R.string.chat_synth);
        setPortraitSpeaking(false);
        scrollToBottom();
        synthesizeNext(card);
    }

    /** 逐句合成，保持原来的自动断句；卡片本身仍是一整段。 */
    private void synthesizeNext(final Card card) {
        if (!running || current != card) {
            return;
        }
        if (card.sentenceIndex >= card.sentences.size()) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    if (current == card) {
                        finishCard(card);
                    }
                }
            });
            return;
        }
        final String sentence = card.sentences.get(card.sentenceIndex);
        final int sentenceIndex = card.sentenceIndex;
        final int revision = card.revision;
        card.status.setText(getString(R.string.card_progress_synth,
                sentenceIndex + 1, card.sentences.size()));
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    File output = new File(chatAudioDir, "card_" + card.id + "_" + sentenceIndex + ".wav");
                    JSONObject request = new JSONObject();
                    String[] plan = currentPlan(sentence);
                    request.put("text", sentence);
                    boolean wholeCard = card.sentences.size() == 1
                            && sentence.equals(card.text);
                    if (wholeCard && card.reading != null && !card.reading.isEmpty()) {
                        request.put("reading", card.reading);
                    }
                    plan = prepareRequest(request, sentence, plan);
                    request.put("language", plan[0]);
                    request.put("phonemizer", plan[1]);
                    request.put("voicebank_id", card.bankId);
                    request.put("method", "waveform-synthesis");
                    request.put("output_path", output.getAbsolutePath());
                    request.put("settings", settings.toJson());
                    if (card.moraDurations != null && card.moraDurations.length > 0) {
                        JSONArray durations = new JSONArray();
                        for (int duration : card.moraDurations) {
                            durations.put(duration);
                        }
                        request.put("mora_durations_ms", durations);
                    }
                    if (card.manualPitchJson != null && !card.manualPitchJson.isEmpty()) {
                        request.put("manual_pitch", new JSONObject(card.manualPitchJson));
                    }
                    String modelId = currentModelId();
                    if (modelId != null) {
                        request.put("model_id", modelId);
                    }
                    final JSONObject result = callOk("synthesize", request.toString())
                            .getJSONObject("result");
                    final String path = result.optString("output_path", output.getAbsolutePath());
                    final File wav = new File(path);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (current != card || revision != card.revision) {
                                if (current == card) {
                                    // 卡片在合成期间被编辑或换了声库：丢弃结果，等用户重新点朗读
                                    card.syncing = false;
                                    card.dirty = true;
                                    card.status.setText(R.string.card_edited);
                                    current = null;
                                    startNext();
                                }
                                return;
                            }
                            card.currentWav = wav;
                            if (paused) {
                                card.syncing = false;
                                card.status.setText(R.string.card_play);
                                current = null;
                                startNext();
                                return;
                            }
                            playSegment(card, wav);
                        }
                    });
                } catch (Throwable error) {
                    final String message = messageOf(error);
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (current != card) {
                                return;
                            }
                            card.syncing = false;
                            card.status.setText(getString(R.string.chat_failed, message));
                            current = null;
                            startNext();
                        }
                    });
                }
            }
        });
    }

    private void playSegment(final Card card, File wav) {
        if (!running || current != card) {
            return;
        }
        if (wav == null || !wav.isFile()) {
            card.status.setText(getString(R.string.chat_failed, "no audio"));
            finishCard(card);
            return;
        }
        try {
            showPortrait(card.bankIndex);
            releasePlayer();
            player = new MediaPlayer();
            player.setDataSource(wav.getAbsolutePath());
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mediaPlayer) {
                    if (current != card) {
                        return;
                    }
                    card.sentenceIndex++;
                    synthesizeNext(card);
                }
            });
            player.prepare();
            player.start();
            card.status.setText(getString(R.string.card_progress_speak,
                    card.sentenceIndex + 1, card.sentences.size()));
            setPortraitSpeaking(true);
        } catch (Exception error) {
            card.status.setText(getString(R.string.chat_failed, messageOf(error)));
            finishCard(card);
        }
    }

    private void finishCard(Card card) {
        card.syncing = false;
        card.dirty = false;
        card.status.setText(R.string.card_play);
        setPortraitSpeaking(false);
        current = null;
        startNext();
    }

    private void finishConversation() {
        running = false;
        current = null;
        sendButton.setEnabled(!banks.isEmpty());
        stopButton.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
        setPortraitSpeaking(false);
        // 队列结束，背景回到顶部当前声库的立绘
        updatePortrait();
        setStatus(getString(R.string.status_ready_voicebank, banks.size()));
    }

    /** 点卡片上的朗读，或卡片菜单里的重读：停掉队列，只重读这一张。 */
    /** 长按卡片头像或卡片菜单：进入这句的完整编辑页。 */
    private void openEditor(Card card) {
        if (card == null) {
            return;
        }
        Intent intent = new Intent(this, UtteranceEditorActivity.class);
        String[] plan = currentPlan(card.text);
        intent.putExtra(UtteranceEditorActivity.EXTRA_TEXT, card.text);
        intent.putExtra(UtteranceEditorActivity.EXTRA_READING, card.reading);
        intent.putExtra(UtteranceEditorActivity.EXTRA_BANK_ID, card.bankId);
        intent.putExtra(UtteranceEditorActivity.EXTRA_BANK_NAME, card.bankName);
        intent.putExtra(UtteranceEditorActivity.EXTRA_LANGUAGE, plan[0]);
        intent.putExtra(UtteranceEditorActivity.EXTRA_PHONEMIZER, plan[1]);
        String model = currentModelId();
        intent.putExtra(UtteranceEditorActivity.EXTRA_MODEL_ID, model == null ? "" : model);
        intent.putExtra(UtteranceEditorActivity.EXTRA_DURATIONS, card.moraDurations);
        intent.putExtra(UtteranceEditorActivity.EXTRA_DURATIONS_EDITED,
                card.moraDurations != null && card.moraDurations.length > 0);
        intent.putExtra(UtteranceEditorActivity.EXTRA_PITCH_JSON, card.manualPitchJson);
        editingCard = card;
        startActivityForResult(intent, REQUEST_EDIT_UTTERANCE);
    }

    // ------------------------------------------------------------------
    // 批量合成：按卡片顺序合成全部段落，合并成一个 WAV 后走 SAF 导出
    // ------------------------------------------------------------------

    private void exportConversationAudio() {
        if (exporting) {
            return;
        }
        if (engine == null || banks.isEmpty()) {
            setStatus(getString(R.string.status_not_ready));
            return;
        }
        List<ExportItem> items = new ArrayList<>();
        for (Card card : cards) {
            if (card.text == null || card.text.trim().isEmpty()) {
                continue;
            }
            String bank = card.bankId;
            if (bank == null || bank.isEmpty()) {
                bank = currentBankId();
            }
            if (bank == null || bank.isEmpty()) {
                continue;
            }
            String[] plan = currentPlan(card.text);
            boolean manual = card.manualPitchJson != null && !card.manualPitchJson.isEmpty()
                    || card.moraDurations != null && card.moraDurations.length > 0;
            if (manual) {
                items.add(new ExportItem(card.text, card.reading, bank, plan[0], plan[1],
                        card.moraDurations, card.manualPitchJson));
                continue;
            }
            List<String> sentences = SentenceSplitter.split(card.text);
            if (sentences.isEmpty()) {
                sentences.add(card.text);
            }
            boolean single = sentences.size() == 1;
            for (String sentence : sentences) {
                String[] sentencePlan = currentPlan(sentence);
                items.add(new ExportItem(sentence, single ? card.reading : "", bank,
                        sentencePlan[0], sentencePlan[1], null, ""));
            }
        }
        if (items.isEmpty()) {
            Toast.makeText(this, R.string.export_audio_empty, Toast.LENGTH_SHORT).show();
            return;
        }

        stopConversation();
        exporting = true;
        sendButton.setEnabled(false);
        stopButton.setVisibility(View.GONE);
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(false);
        progress.setProgressCompat(0, false);
        setStatus(getString(R.string.export_audio_progress, 0, items.size()));

        final JSONObject settingsJson;
        try {
            settingsJson = settings.toJson();
        } catch (JSONException error) {
            exporting = false;
            progress.setVisibility(View.GONE);
            sendButton.setEnabled(!banks.isEmpty());
            setStatus(getString(R.string.export_audio_failed, messageOf(error)));
            return;
        }
        final String modelId = currentModelId();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                doExport(items, modelId, settingsJson);
            }
        });
    }

    private void doExport(List<ExportItem> items, String modelId, JSONObject settingsJson) {
        File output = new File(chatAudioDir, "batch_export.wav");
        RandomAccessFile out = null;
        int sampleRate = 0;
        int channels = 0;
        long dataBytes = 0;
        try {
            out = new RandomAccessFile(output, "rw");
            out.setLength(0);
            writeDummyWavHeader(out);
            for (int index = 0; index < items.size(); index++) {
                ExportItem item = items.get(index);
                File segment = new File(chatAudioDir, "batch_" + index + ".wav");
                JSONObject request = new JSONObject();
                request.put("text", item.text);
                if (item.reading != null && !item.reading.isEmpty()) {
                    request.put("reading", item.reading);
                }
                String[] plan = prepareRequest(request, item.text,
                        new String[]{item.language, item.phonemizer});
                request.put("language", plan[0]);
                request.put("phonemizer", plan[1]);
                request.put("voicebank_id", item.bankId);
                request.put("method", "waveform-synthesis");
                request.put("output_path", segment.getAbsolutePath());
                request.put("settings", settingsJson);
                if (item.durations != null && item.durations.length > 0) {
                    JSONArray durations = new JSONArray();
                    for (int duration : item.durations) {
                        durations.put(duration);
                    }
                    request.put("mora_durations_ms", durations);
                }
                if (item.pitchJson != null && !item.pitchJson.isEmpty()) {
                    request.put("manual_pitch", new JSONObject(item.pitchJson));
                }
                if (modelId != null && !modelId.isEmpty()) {
                    request.put("model_id", modelId);
                }
                JSONObject result = callOk("synthesize", request.toString())
                        .getJSONObject("result");
                File wav = new File(result.optString("output_path", segment.getAbsolutePath()));
                WavClip clip = readWav(wav);
                if (clip == null || clip.pcm.length == 0) {
                    throw new IOException("empty WAV: " + wav);
                }
                if (sampleRate == 0) {
                    sampleRate = clip.sampleRate;
                    channels = clip.channels;
                } else if (sampleRate != clip.sampleRate || channels != clip.channels) {
                    throw new IOException("WAV format changed: "
                            + clip.sampleRate + "Hz/" + clip.channels + "ch");
                }
                out.write(clip.pcm);
                dataBytes += clip.pcm.length;
                //noinspection ResultOfMethodCallIgnored
                wav.delete();
                final int done = index + 1;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        progress.setProgressCompat(done, true);
                        setStatus(getString(R.string.export_audio_progress, done, items.size()));
                    }
                });
                if (index + 1 < items.size()) {
                    writeSilence(out, sampleRate, channels, EXPORT_GAP_MS);
                    dataBytes += sampleRate * channels * 2L * EXPORT_GAP_MS / 1000L;
                }
            }
            if (dataBytes <= 0) {
                throw new IOException("nothing to export");
            }
            out.seek(0);
            writeWavHeader(out, sampleRate, channels, dataBytes);
            out.close();
            out = null;
            final File ready = output;
            main.post(new Runnable() {
                @Override
                public void run() {
                    onExportReady(ready);
                }
            });
        } catch (Throwable error) {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
            //noinspection ResultOfMethodCallIgnored
            output.delete();
            failExport(error);
        }
    }

    // ------------------------------------------------------------------
    // 对话页 USTX 导出：全部卡片 → 一个 USTX 工程
    // ------------------------------------------------------------------

    private void exportConversationUstx() {
        if (exporting) {
            return;
        }
        if (engine == null || cards.isEmpty()) {
            Toast.makeText(this, R.string.export_ustx_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        stopConversation();
        exporting = true;
        sendButton.setEnabled(false);
        stopButton.setVisibility(View.GONE);
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(false);
        progress.setProgressCompat(0, false);
        setStatus(getString(R.string.export_ustx_progress, 0, cards.size()));
        worker.execute(new Runnable() {
            @Override
            public void run() {
                doExportUstx();
            }
        });
    }

    private void doExportUstx() {
        File output = new File(chatAudioDir, "chat_export.ustx");
        try {
            JSONArray utterances = new JSONArray();
            for (int index = 0; index < cards.size(); index++) {
                Card card = cards.get(index);
                if (card.text == null || card.text.trim().isEmpty()) {
                    continue;
                }
                String bankId = card.bankId;
                if (bankId == null || bankId.isEmpty()) {
                    bankId = currentBankId();
                }
                if (bankId == null || bankId.isEmpty()) {
                    continue;
                }
                String[] plan = currentPlan(card.text);
                boolean enToJa = "en-ja".equals(plan[1]);
                String analyzeText = card.text;
                String reading = card.reading == null ? "" : card.reading;
                if (enToJa) {
                    JSONObject arpaRequest = new JSONObject();
                    arpaRequest.put("text", card.text);
                    arpaRequest.put("language", "en");
                    arpaRequest.put("phonemizer", "en-arpasing");
                    arpaRequest.put("voicebank_id", bankId);
                    String kana = EnglishToJapanese.fromArpabet(callOk("analyze", arpaRequest.toString())
                            .getJSONObject("result").optString("reading", ""));
                    if (!kana.isEmpty()) {
                        reading = kana;
                        analyzeText = kana;
                    }
                    plan = new String[]{"ja", "ja-kana"};
                } else if (reading != null && !reading.isEmpty()
                        && "ja-kana".equals(plan[1])) {
                    // 编辑器保存的假名读音优先，避免重新分词后音素变化
                    analyzeText = reading;
                }

                JSONObject analyzeRequest = new JSONObject();
                analyzeRequest.put("text", analyzeText);
                analyzeRequest.put("language", plan[0]);
                analyzeRequest.put("phonemizer", plan[1]);
                analyzeRequest.put("voicebank_id", bankId);
                JSONObject analyzed = callOk("analyze", analyzeRequest.toString()).getJSONObject("result");
                if (reading == null || reading.isEmpty()) {
                    reading = analyzed.optString("reading", "");
                }
                JSONArray morae = analyzed.optJSONArray("morae");
                if (morae == null) {
                    morae = new JSONArray();
                }

                JSONObject utterance = new JSONObject();
                utterance.put("text", card.text);
                utterance.put("voicebank_id", bankId);
                utterance.put("language", plan[0]);
                utterance.put("phonemizer", plan[1]);
                utterance.put("method", "waveform-synthesis");
                utterance.put("tone", "C4");
                utterance.put("mora_duration_ms", settings.mora);
                utterance.put("pause_duration_ms", settings.pause);
                utterance.put("intonation", settings.intonation);
                boolean foreign = enToJa || "ja-zh".equals(plan[1])
                        || "zh-cvvc".equals(plan[1]);
                utterance.put("apply_pitch", !foreign);
                String modelId = currentModelId();
                if (modelId != null && !modelId.isEmpty()) {
                    utterance.put("model_id", modelId);
                }

                if (card.moraDurations != null && card.moraDurations.length > 0) {
                    JSONArray durations = new JSONArray();
                    for (int duration : card.moraDurations) {
                        durations.put(duration);
                    }
                    utterance.put("mora_durations_ms", durations);
                    utterance.put("manual_mora_duration_edited", true);
                }
                if (card.manualPitchJson != null && !card.manualPitchJson.isEmpty()) {
                    JSONObject manual = new JSONObject(card.manualPitchJson);
                    JSONArray points = manual.optJSONArray("points");
                    JSONArray pitchPoints = new JSONArray();
                    int length = morae.length();
                    for (int i = 0; i < length; i++) {
                        pitchPoints.put(0.0);
                    }
                    if (points != null) {
                        for (int i = 0; i < points.length(); i++) {
                            JSONObject point = points.optJSONObject(i);
                            if (point == null) {
                                continue;
                            }
                            int position = point.optInt("position", point.optInt("mora", -1));
                            if (position >= 0 && position < length) {
                                pitchPoints.put(position, point.optDouble("cents", 0.0));
                            }
                        }
                    }
                    utterance.put("pitch_points", pitchPoints);
                    utterance.put("manual_pitch_edited", true);
                }

                JSONObject cache = new JSONObject();
                cache.put("reading", reading);
                cache.put("morae", morae);
                utterance.put("analysis_cache", cache);
                utterances.put(utterance);

                final int done = index + 1;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        progress.setProgressCompat(done, true);
                        setStatus(getString(R.string.export_ustx_progress, done, cards.size()));
                    }
                });
            }
            if (utterances.length() == 0) {
                throw new IOException("nothing to export");
            }
            JSONObject project = new JSONObject();
            project.put("format", "utautts-project");
            project.put("format_version", 8);
            project.put("utterances", utterances);
            JSONObject request = new JSONObject();
            request.put("output_path", output.getAbsolutePath());
            request.put("project", project);
            callOk("exportUstx", request.toString());
            final File ready = output;
            main.post(new Runnable() {
                @Override
                public void run() {
                    onUstxReady(ready);
                }
            });
        } catch (Throwable error) {
            //noinspection ResultOfMethodCallIgnored
            output.delete();
            main.post(new Runnable() {
                @Override
                public void run() {
                    exporting = false;
                    progress.setVisibility(View.GONE);
                    sendButton.setEnabled(!banks.isEmpty());
                    setStatus(getString(R.string.export_ustx_failed, messageOf(error)));
                }
            });
        }
    }

    private void onUstxReady(File file) {
        pendingUstxFile = file;
        pendingUstxName = "utautts_"
                + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".ustx";
        progress.setVisibility(View.GONE);
        setStatus(getString(R.string.export_ustx_ready));
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE, pendingUstxName);
        try {
            startActivityForResult(intent, REQUEST_EXPORT_USTX);
        } catch (ActivityNotFoundException error) {
            exporting = false;
            sendButton.setEnabled(!banks.isEmpty());
            setStatus(getString(R.string.export_ustx_failed, messageOf(error)));
        }
    }

    private void writeUstx(Uri target) {
        final File source = pendingUstxFile;
        if (source == null || !source.isFile()) {
            exporting = false;
            sendButton.setEnabled(!banks.isEmpty());
            setStatus(getString(R.string.export_ustx_failed, "export file is missing"));
            return;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                InputStream in = null;
                OutputStream stream = null;
                try {
                    stream = getContentResolver().openOutputStream(target);
                    if (stream == null) {
                        throw new IOException("cannot open output");
                    }
                    in = new FileInputStream(source);
                    byte[] buffer = new byte[1 << 16];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        stream.write(buffer, 0, read);
                    }
                    stream.flush();
                    //noinspection ResultOfMethodCallIgnored
                    source.delete();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            exporting = false;
                            pendingUstxFile = null;
                            sendButton.setEnabled(!banks.isEmpty());
                            Toast.makeText(ChatActivity.this,
                                    getString(R.string.export_ustx_done, pendingUstxName),
                                    Toast.LENGTH_LONG).show();
                            setStatus(getString(R.string.status_ready_voicebank, banks.size()));
                        }
                    });
                } catch (Throwable error) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            exporting = false;
                            progress.setVisibility(View.GONE);
                            sendButton.setEnabled(!banks.isEmpty());
                            setStatus(getString(R.string.export_ustx_failed, messageOf(error)));
                        }
                    });
                } finally {
                    closeQuietly(in);
                    closeQuietly(stream);
                }
            }
        });
    }

    private void onExportReady(File file) {
        pendingExportFile = file;
        pendingExportName = "utautts_"
                + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".wav";
        progress.setVisibility(View.GONE);
        setStatus(getString(R.string.export_audio_ready));
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/wav");
        intent.putExtra(Intent.EXTRA_TITLE, pendingExportName);
        try {
            startActivityForResult(intent, REQUEST_EXPORT_AUDIO);
        } catch (ActivityNotFoundException error) {
            failExport(error);
        }
    }

    private void writeExport(Uri target) {
        final File source = pendingExportFile;
        if (source == null || !source.isFile()) {
            failExport(new IOException("export file is missing"));
            return;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                InputStream in = null;
                OutputStream stream = null;
                try {
                    ContentResolver resolver = getContentResolver();
                    stream = resolver.openOutputStream(target);
                    if (stream == null) {
                        throw new IOException("cannot open output");
                    }
                    in = new FileInputStream(source);
                    byte[] buffer = new byte[1 << 16];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        stream.write(buffer, 0, read);
                    }
                    stream.flush();
                    //noinspection ResultOfMethodCallIgnored
                    source.delete();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            finishExportSuccess();
                        }
                    });
                } catch (Throwable error) {
                    failExport(error);
                } finally {
                    closeQuietly(in);
                    closeQuietly(stream);
                }
            }
        });
    }

    private void finishExportSuccess() {
        exporting = false;
        pendingExportFile = null;
        progress.setVisibility(View.GONE);
        sendButton.setEnabled(!banks.isEmpty());
        setStatus(getString(R.string.export_audio_done, pendingExportName));
        Toast.makeText(this, getString(R.string.export_audio_done, pendingExportName),
                Toast.LENGTH_LONG).show();
    }

    private void cancelExport() {
        exporting = false;
        if (pendingExportFile != null) {
            //noinspection ResultOfMethodCallIgnored
            pendingExportFile.delete();
            pendingExportFile = null;
        }
        progress.setVisibility(View.GONE);
        sendButton.setEnabled(!banks.isEmpty());
        setStatus(getString(R.string.export_audio_cancelled));
    }

    private void failExport(Throwable error) {
        final String detail = messageOf(error);
        main.post(new Runnable() {
            @Override
            public void run() {
                exporting = false;
                if (pendingExportFile != null) {
                    //noinspection ResultOfMethodCallIgnored
                    pendingExportFile.delete();
                    pendingExportFile = null;
                }
                progress.setVisibility(View.GONE);
                sendButton.setEnabled(!banks.isEmpty());
                setStatus(getString(R.string.export_audio_failed, detail));
                Toast.makeText(ChatActivity.this,
                        getString(R.string.export_audio_failed, detail), Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException ignored) {
        }
    }

    private static final class ExportItem {
        final String text;
        final String reading;
        final String bankId;
        final String language;
        final String phonemizer;
        final int[] durations;
        final String pitchJson;

        ExportItem(String text, String reading, String bankId, String language, String phonemizer,
                   int[] durations, String pitchJson) {
            this.text = text;
            this.reading = reading == null ? "" : reading;
            this.bankId = bankId;
            this.language = language;
            this.phonemizer = phonemizer;
            this.durations = durations == null ? null : durations.clone();
            this.pitchJson = pitchJson == null ? "" : pitchJson;
        }
    }

    private static final class WavClip {
        final int sampleRate;
        final int channels;
        final byte[] pcm;

        WavClip(int sampleRate, int channels, byte[] pcm) {
            this.sampleRate = sampleRate;
            this.channels = channels;
            this.pcm = pcm;
        }
    }

    /** 读取引擎输出的 WAV：只取 fmt 与 data，要求 16-bit PCM。 */
    private static WavClip readWav(File file) throws IOException {
        if (file == null || !file.isFile() || file.length() <= 0) {
            return null;
        }
        byte[] all = new byte[(int) file.length()];
        try (InputStream in = new FileInputStream(file)) {
            int read = 0;
            while (read < all.length) {
                int count = in.read(all, read, all.length - read);
                if (count < 0) {
                    break;
                }
                read += count;
            }
            if (read < all.length) {
                throw new IOException("short WAV: " + file);
            }
        }
        int sampleRate = 0;
        int channels = 0;
        int bits = 0;
        int format = 0;
        byte[] pcm = null;
        int position = 12;
        while (position + 8 <= all.length) {
            String id = new String(all, position, 4, java.nio.charset.StandardCharsets.US_ASCII);
            int size = readLe32(all, position + 4);
            int start = position + 8;
            int end = Math.min(all.length, start + Math.max(0, size));
            if ("fmt ".equals(id) && size >= 16) {
                format = readLe16(all, start);
                channels = readLe16(all, start + 2);
                sampleRate = readLe32(all, start + 4);
                bits = readLe16(all, start + 14);
            } else if ("data".equals(id)) {
                pcm = Arrays.copyOfRange(all, start, end);
            }
            position = start + Math.max(0, size) + (size & 1);
        }
        if (format != 1 || channels <= 0 || sampleRate <= 0 || bits != 16 || pcm == null) {
            throw new IOException("unsupported WAV: fmt=" + format + " bits=" + bits);
        }
        return new WavClip(sampleRate, channels, pcm);
    }

    private static int readLe16(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    private static int readLe32(byte[] data, int offset) {
        return (data[offset] & 0xFF)
                | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16)
                | ((data[offset + 3] & 0xFF) << 24);
    }

    private static void writeDummyWavHeader(RandomAccessFile out) throws IOException {
        byte[] zeros = new byte[44];
        out.write(zeros);
    }

    private static void writeWavHeader(RandomAccessFile out, int sampleRate, int channels,
                                       long dataBytes) throws IOException {
        int byteRate = sampleRate * channels * 2;
        int blockAlign = channels * 2;
        out.writeBytes("RIFF");
        writeLe32(out, 36 + dataBytes);
        out.writeBytes("WAVE");
        out.writeBytes("fmt ");
        writeLe32(out, 16);
        writeLe16(out, 1);
        writeLe16(out, channels);
        writeLe32(out, sampleRate);
        writeLe32(out, byteRate);
        writeLe16(out, blockAlign);
        writeLe16(out, 16);
        out.writeBytes("data");
        writeLe32(out, dataBytes);
    }

    private static void writeLe16(RandomAccessFile out, int value) throws IOException {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
    }

    private static void writeLe32(RandomAccessFile out, long value) throws IOException {
        out.write((int) (value & 0xFF));
        out.write((int) ((value >> 8) & 0xFF));
        out.write((int) ((value >> 16) & 0xFF));
        out.write((int) ((value >> 24) & 0xFF));
    }

    private static void writeSilence(RandomAccessFile out, int sampleRate, int channels,
                                     int millis) throws IOException {
        long bytes = (long) sampleRate * channels * 2L * millis / 1000L;
        bytes -= bytes % (channels * 2L);
        byte[] zeros = new byte[1024];
        long left = bytes;
        while (left > 0) {
            int count = (int) Math.min(zeros.length, left);
            out.write(zeros, 0, count);
            left -= count;
        }
    }

    private void replayCard(final Card card) {
        if (card.text == null || card.text.trim().isEmpty()) {
            return;
        }
        stopConversation();
        beginCard(card);
    }

    private void stopConversation() {
        queue.clear();
        releasePlayer();
        if (current != null) {
            current.revision++;
            current.syncing = false;
            current.status.setText(R.string.card_play);
        }
        current = null;
        running = false;
        sendButton.setEnabled(!banks.isEmpty());
        stopButton.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
        setPortraitSpeaking(false);
        updatePortrait();
    }

    /** 从第一张卡片开始连续合成 / 播放全部对话。 */
    private void playAllCards() {
        if (cards.isEmpty()) {
            Toast.makeText(this, R.string.export_audio_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        stopConversation();
        for (Card card : cards) {
            if (card.text != null && !card.text.trim().isEmpty()) {
                queue.add(card);
            }
        }
        sendButton.setEnabled(false);
        startNext();
    }

    private void clearConversation() {
        stopConversation();
        cards.clear();
        chatContainer.removeAllViews();
        cardSequence = 0;
        deleteRecursively(chatAudioDir);
        //noinspection ResultOfMethodCallIgnored
        chatAudioDir.mkdirs();
        showIntro();
        setStatus(getString(R.string.status_ready_voicebank, banks.size()));
    }

    private void scrollToBottom() {
        if (!appPrefs.autoScroll) {
            return;
        }
        chatScroll.post(new Runnable() {
            @Override
            public void run() {
                chatScroll.fullScroll(View.FOCUS_DOWN);
            }
        });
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

    /**
     * 对特殊语言计划做请求预处理：
     * - en-ja：调用引擎 en-arpasing 得到 ARPAbet，再转假名，改用 ja-kana；
     * - ja-zh / zh-cvvc：日语声库唱中文时关闭自动语调，避免韵律模型把中文
     *   四声预测成明显错误的高低声调（比继续套日语 pitch 更稳定）。
     */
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
                // 英文 G2P 不可用时退回普通英文合成，至少不把英文硬塞进假名
                return plan;
            }
        }
        if (plan != null && ("ja-zh".equals(plan[1]) || "zh-cvvc".equals(plan[1]))) {
            request.put("apply_pitch", false);
        }
        return plan;
    }

    private String currentModelId() {
        if (models.isEmpty()) {
            return null;
        }
        int index = Math.max(0, Math.min(selectedModel, models.size() - 1));
        String id = models.get(index).optString("id");
        return id.isEmpty() ? null : id;
    }

    private String currentBankId() {
        if (banks.isEmpty()) {
            return null;
        }
        int index = Math.max(0, Math.min(selectedBank, banks.size() - 1));
        return banks.get(index).optString("id");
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

    // ------------------------------------------------------------------
    // 声库立绘
    // ------------------------------------------------------------------

    private static final class PortraitEntry {
        final Bitmap bitmap;
        final float idleAlpha;
        final float activeAlpha;
        final String label;

        PortraitEntry(Bitmap bitmap, float idleAlpha, float activeAlpha, String label) {
            this.bitmap = bitmap;
            this.idleAlpha = idleAlpha;
            this.activeAlpha = activeAlpha;
            this.label = label;
        }
    }

    /** 顶部声库下拉对应的立绘（预览与待机背景）。 */
    private void updatePortrait() {
        showPortrait(Math.max(0, Math.min(selectedBank, banks.size() - 1)));
    }

    /**
     * 切换到某个声库的立绘。每句朗读前按该句自己的 bankIndex 调用，
     * 因此同一段对话里不同消息可以各自显示自己的声库立绘。
     */
    private void showPortrait(int index) {
        if (banks.isEmpty() || index < 0 || index >= banks.size()) {
            portrait.setVisibility(View.GONE);
            portraitLabel.setVisibility(View.GONE);
            portraitShown = -1;
            return;
        }
        PortraitEntry entry = portraits.get(index);
        if (entry == null) {
            entry = loadPortrait(index);
            if (entry == null) {
                portrait.setImageDrawable(null);
                portrait.setVisibility(View.GONE);
                portraitLabel.setVisibility(View.GONE);
                portraitShown = -1;
                return;
            }
            portraits.put(index, entry);
            trimPortraits();
        }
        // 取消上一句残留的淡入动画，否则会把新立绘的透明度拖回旧声库的值
        portrait.animate().cancel();
        portraitIdleAlpha = entry.idleAlpha;
        portraitActiveAlpha = entry.activeAlpha;
        portrait.setImageBitmap(entry.bitmap);
        portrait.setVisibility(View.VISIBLE);
        portrait.setAlpha(entry.idleAlpha);
        portraitLabel.setText(entry.label);
        portraitLabel.setVisibility(View.VISIBLE);
        portraitShown = index;
    }

    /** 只缓存最近两个声库的立绘；被淘汰且未在显示中的 Bitmap 立即回收。 */
    private void trimPortraits() {
        while (portraits.size() > 2) {
            java.util.Iterator<Map.Entry<Integer, PortraitEntry>> it = portraits.entrySet().iterator();
            Map.Entry<Integer, PortraitEntry> eldest = it.next();
            PortraitEntry value = eldest.getValue();
            it.remove();
            if (eldest.getKey() != portraitShown && value.bitmap != null && !value.bitmap.isRecycled()) {
                value.bitmap.recycle();
            }
        }
    }

    private PortraitEntry loadPortrait(int index) {
        JSONObject bank = banks.get(index);
        File directory = bankDirectory(bank);
        PortraitConfig config = PortraitConfig.load(directory);
        if (config.image == null) {
            return null;
        }
        try {
            // OpenUtau：portrait_height 为 0 时把高于 800px 的图缩到 800px；否则按配置高度。
            int targetHeight = config.height > 0
                    ? config.height
                    : Math.max(800, getResources().getDisplayMetrics().heightPixels);
            float idle = Math.max(0.15f, Math.min(config.opacity, 0.42f));
            float active = Math.max(idle, Math.min(config.opacity, 0.85f));
            Bitmap bitmap = decodeSampled(config.image, targetHeight);
            if (bitmap == null) {
                return null;
            }
            String label = config.name == null || config.name.isEmpty()
                    ? bank.optString("name", bank.optString("id"))
                    : config.name;
            return new PortraitEntry(bitmap, idle, active, label);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private File bankDirectory(JSONObject bank) {
        String path = bank.optString("path", "");
        File direct = path.isEmpty() ? null : new File(path);
        if (direct != null && direct.isDirectory()) {
            return direct;
        }
        return new File(voiceDir, bank.optString("id"));
    }

    private Bitmap decodeSampled(File file, int targetHeight) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        int sample = 1;
        int width = bounds.outWidth;
        int height = bounds.outHeight;
        int maxWidth = Math.max(targetHeight, getResources().getDisplayMetrics().widthPixels);
        while (height / sample > targetHeight || width / sample > maxWidth) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
    }

    private void setPortraitSpeaking(boolean speaking) {
        if (portrait.getVisibility() != View.VISIBLE) {
            return;
        }
        if (!appPrefs.portraitHighlight) {
            // 关闭「朗读提亮」后保持待机透明度，不做缩放和淡入淡出
            portrait.animate().cancel();
            portrait.setAlpha(portraitIdleAlpha);
            portrait.setScaleX(1f);
            portrait.setScaleY(1f);
            return;
        }
        portrait.animate()
                .alpha(speaking ? portraitActiveAlpha : portraitIdleAlpha)
                .scaleX(speaking ? 1.03f : 1.0f)
                .scaleY(speaking ? 1.03f : 1.0f)
                .setDuration(350)
                .start();
    }

    // ------------------------------------------------------------------
    // 选择器渲染
    // ------------------------------------------------------------------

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
                updatePortrait();
            }
        });
    }

    private String[] planLabels() {
        return new String[]{
                getString(R.string.synth_lang_auto),
                getString(R.string.synth_lang_ja),
                getString(R.string.synth_lang_zhja),
                getString(R.string.synth_lang_en),
                getString(R.string.synth_lang_zh),
                getString(R.string.synth_lang_enja)
        };
    }

    private int clampPlan(int plan) {
        return Math.max(0, Math.min(plan, PLANS.length - 1));
    }

    /** 二级菜单里的「合成语言」：只影响之后发送的消息，选择即保存为默认。 */
    private void showPlanDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.action_synth_language)
                .setSingleChoiceItems(planLabels(), clampPlan(selectedPlan),
                        new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                dialog.dismiss();
                                selectedPlan = which;
                                appPrefs.plan = which;
                                appPrefs.save(ChatActivity.this);
                                refreshMenuTitles();
                            }
                        })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** 二级菜单里的「模型」：模型列表由引擎返回，第一项是引擎默认。 */
    private void showModelDialog() {
        if (models.isEmpty()) {
            Toast.makeText(this, R.string.status_not_ready, Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> labels = new ArrayList<>();
        for (JSONObject item : models) {
            labels.add(item.optString("name", item.optString("id")));
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.action_model)
                .setSingleChoiceItems(labels.toArray(new String[0]), selectedModel,
                        new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                dialog.dismiss();
                                selectedModel = which;
                                appPrefs.modelId = models.get(which).optString("id", "");
                                appPrefs.save(ChatActivity.this);
                                refreshMenuTitles();
                            }
                        })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** 启动时按保存的模型 id 找回下标；模型被删掉则回到默认。 */
    private void restoreSelectedModel() {
        selectedModel = 0;
        if (appPrefs.modelId == null || appPrefs.modelId.isEmpty()) {
            return;
        }
        for (int index = 0; index < models.size(); index++) {
            if (appPrefs.modelId.equals(models.get(index).optString("id"))) {
                selectedModel = index;
                return;
            }
        }
    }

    private void refreshMenuTitles() {
        if (toolbar == null) {
            return;
        }
        MenuItem planItem = toolbar.getMenu().findItem(R.id.action_synth_language);
        if (planItem != null) {
            int plan = clampPlan(selectedPlan);
            planItem.setTitle(getString(R.string.menu_value,
                    getString(R.string.action_synth_language), planLabels()[plan]));
        }
        MenuItem modelItem = toolbar.getMenu().findItem(R.id.action_model);
        if (modelItem != null) {
            String model = models.isEmpty()
                    ? getString(R.string.model_default)
                    : models.get(Math.max(0, Math.min(selectedModel, models.size() - 1)))
                            .optString("name", getString(R.string.model_default));
            modelItem.setTitle(getString(R.string.menu_value,
                    getString(R.string.action_model), model));
        }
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


    // ------------------------------------------------------------------
    // 导入（与单句模式共用 VoicebankInstaller）
    // ------------------------------------------------------------------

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

    /** 选择外部歌手根目录（可包含多个歌手子文件夹）。 */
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
            // 某些文件管理器不支持持久授权，仍按本次授权读取
        }
        appPrefs.externalSingerUri = uri.toString();
        appPrefs.save(this);
        showImportProgress();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<String> imported = VoicebankInstaller.importSingerTree(
                            ChatActivity.this, uri, voiceDir, new VoicebankInstaller.Progress() {
                                @Override
                                public void onProgress(int percent, String label) {
                                    updateImportProgress(percent, label);
                                }
                            });
                    JSONObject list = callOk("reloadVoicebanks", null).getJSONObject("result");
                    applyVoicebanks(list);
                    final int count = imported.size();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            dismissImportProgress();
                            renderVoicebanks();
                            sendButton.setEnabled(!banks.isEmpty());
                            updatePortrait();
                            Toast.makeText(ChatActivity.this,
                                    getString(R.string.import_singers_done, count),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (Throwable error) {
                    failImport(error);
                }
            }
        });
    }

    /** 启动时自动扫描上次选择的外部歌手文件夹，只补新增歌手。 */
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
            // 外部目录不可用（权限撤销 / SD 卡拔出）不应阻塞启动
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

    /** ZIP 已在 Java 侧解压：这样可以按用户选择解码文件名与包内文本。 */
    private void installZipWithEncoding(final Uri uri,
                                        final VoicebankInstaller.Encoding fileName,
                                        final VoicebankInstaller.Encoding text) {
        showImportProgress();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String installed = VoicebankInstaller.installArchive(
                            ChatActivity.this, uri, voiceDir, fileName, text,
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
                    String installed = VoicebankInstaller.copyTree(ChatActivity.this, uri, voiceDir,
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
                sendButton.setEnabled(!banks.isEmpty());
                updatePortrait();
                Toast.makeText(ChatActivity.this, getString(R.string.import_done, name), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showImportProgress() {
        LinearProgressIndicator indicator = new LinearProgressIndicator(this);
        indicator.setIndeterminate(true);
        indicator.setMax(100);
        int padding = dp(24);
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

    private void failImport(final Throwable error) {
        main.post(new Runnable() {
            @Override
            public void run() {
                dismissImportProgress();
                new MaterialAlertDialogBuilder(ChatActivity.this)
                        .setTitle(R.string.import_title)
                        .setMessage(getString(R.string.import_failed, messageOf(error)))
                        .setPositiveButton(R.string.close, null)
                        .show();
            }
        });
    }

    private void applyEditorResult(Intent data) {
        Card card = editingCard;
        editingCard = null;
        if (card == null) {
            return;
        }
        if (current == card) {
            stopConversation();
        }
        String newText = data.getStringExtra(UtteranceEditorActivity.EXTRA_TEXT);
        if (newText != null) {
            card.text = newText;
            card.body.setText(newText);
        }
        card.reading = data.getStringExtra(UtteranceEditorActivity.EXTRA_READING);
        if (card.reading == null) {
            card.reading = "";
        }
        int[] durations = data.getIntArrayExtra(UtteranceEditorActivity.EXTRA_DURATIONS);
        card.moraDurations = durations == null ? new int[0] : durations;
        String pitch = data.getStringExtra(UtteranceEditorActivity.EXTRA_PITCH_JSON);
        card.manualPitchJson = pitch == null ? "" : pitch;
        card.revision++;
        card.currentWav = null;
        card.dirty = true;
        card.status.setText(R.string.chat_edited_in_editor);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_EXPORT_AUDIO) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                writeExport(data.getData());
            } else {
                cancelExport();
            }
            return;
        }
        if (requestCode == REQUEST_EXPORT_USTX) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                writeUstx(data.getData());
            } else {
                pendingUstxFile = null;
                exporting = false;
                sendButton.setEnabled(!banks.isEmpty());
                progress.setVisibility(View.GONE);
                setStatus(getString(R.string.status_ready_voicebank, banks.size()));
            }
            return;
        }
        if (resultCode != Activity.RESULT_OK || data == null) {
            return;
        }
        if (requestCode == REQUEST_EDIT_UTTERANCE) {
            applyEditorResult(data);
            return;
        }
        Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        if (requestCode == REQUEST_IMPORT_ZIP) {
            startImportZip(uri);
        } else if (requestCode == REQUEST_IMPORT_TREE) {
            startImportTree(uri);
        } else if (requestCode == REQUEST_IMPORT_SINGERS) {
            startImportSingers(uri);
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private JSONObject callOk(String method, String requestJson) throws JSONException {
        if (engine == null) {
            throw new IllegalStateException("engine is not ready");
        }
        String raw = EngineRuntime.call(engine, method, requestJson);
        if (raw == null) {
            throw new JSONException(method + ": no response");
        }
        JSONObject envelope = new JSONObject(raw);
        if (!envelope.optBoolean("ok", false)) {
            throw new IllegalStateException(envelope.optString("error", "unknown error"));
        }
        return envelope;
    }

    private void setStatus(final String text) {
        main.post(new Runnable() {
            @Override
            public void run() {
                statusView.setText(text);
                statusView.setVisibility(View.VISIBLE);
            }
        });
    }

    private void fail(final String title, final Throwable error) {
        main.post(new Runnable() {
            @Override
            public void run() {
                sendButton.setEnabled(false);
                String detail = messageOf(error);
                String message = title.contains(detail) ? title : title + "\n\n" + detail;
                new MaterialAlertDialogBuilder(ChatActivity.this)
                        .setTitle(R.string.app_name)
                        .setMessage(message)
                        .setPositiveButton(R.string.close, null)
                        .show();
            }
        });
    }

    private int getColorAttr(int attr) {
        android.util.TypedValue value = new android.util.TypedValue();
        getTheme().resolveAttribute(attr, value, true);
        return value.data;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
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

    private void releasePlayer() {
        if (player != null) {
            try {
                player.stop();
            } catch (Exception ignored) {
                // 停止前已经结束
            }
            player.release();
            player = null;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        paused = true;
        stopConversation();
    }


    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopConversation();
        if (pendingExportFile != null) {
            //noinspection ResultOfMethodCallIgnored
            pendingExportFile.delete();
            pendingExportFile = null;
        }
        dismissImportProgress();
        for (PortraitEntry entry : portraits.values()) {
            if (entry.bitmap != null && !entry.bitmap.isRecycled()) {
                entry.bitmap.recycle();
            }
        }
        portraits.clear();
        for (Bitmap bitmap : avatars.values()) {
            if (bitmap != null && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
        }
        avatars.clear();
        engine = null;
        final boolean release = engineAcquired;
        engineAcquired = false;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                if (release) {
                    EngineRuntime.release();
                }
            }
        });
    }
}
