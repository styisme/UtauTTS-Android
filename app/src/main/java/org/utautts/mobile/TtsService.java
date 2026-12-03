package org.utautts.mobile;

import android.media.AudioFormat;
import android.os.Build;
import android.speech.tts.SynthesisCallback;
import android.speech.tts.SynthesisRequest;
import android.speech.tts.TextToSpeech;
import android.speech.tts.TextToSpeechService;
import android.speech.tts.Voice;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * Android TTS 引擎入口。
 *
 * 系统「文字转语音」选中 UtauTTS 后，其它应用调用 TextToSpeech.speak() 会走到这里：
 * 文本 → Go 引擎 synthesize → WAV → 按 RIFF 头解析成 PCM → SynthesisCallback。
 *
 * 声库来自设置页的「Android TTS 声库」；没有设置时取引擎返回的第一个声库。
 */
public class TtsService extends TextToSpeechService {
    private final Object engineLock = new Object();

    private Engine engine;
    private boolean engineAcquired;
    private String defaultBankId;
    private volatile String lastLanguage = "jpn";
    private volatile boolean stopRequested;

    @Override
    public void onCreate() {
        super.onCreate();
        // 先预热一次数据解压：系统绑定引擎时后台做，避免第一次 speak 卡住调用方。
        if (!EngineRuntime.isReady(this)) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        EngineRuntime.ensureData(TtsService.this, null);
                    } catch (Throwable ignored) {
                    }
                }
            }, "tts-prewarm").start();
        }
    }

    @Override
    protected String[] onGetLanguage() {
        // TextToSpeechService 要求 [ISO 639-2 语言, 国家, 变体]
        return new String[]{lastLanguage, "", ""};
    }

    // ------------------------------------------------------------------
    // 系统 TTS 设置页的声库 / 语言列表
    //
    // 只实现 onGetLanguage 时，部分 ROM 的「文字转语音」设置页会认为引擎没有
    // 可用 voice，从而根本不在列表里显示或直接判定不可用。这里按 Android
    // TextToSpeechService 的标准实现补上 voice 枚举。
    // ------------------------------------------------------------------

    @Override
    public List<Voice> onGetVoices() {
        List<Voice> voices = new ArrayList<>();
        voices.add(voice("utautts-ja", Locale.JAPANESE));
        voices.add(voice("utautts-zh", Locale.SIMPLIFIED_CHINESE));
        voices.add(voice("utautts-en", Locale.US));
        return voices;
    }

    @Override
    public String onGetDefaultVoiceNameFor(String lang, String country, String variant) {
        String code = lang == null ? "" : lang.toLowerCase(Locale.ROOT);
        if (code.equals("zho") || code.equals("zh") || code.equals("cmn")) {
            return "utautts-zh";
        }
        if (code.equals("eng") || code.equals("en")) {
            return "utautts-en";
        }
        return "utautts-ja";
    }

    @Override
    public int onIsValidVoiceName(String voiceName) {
        return "utautts-ja".equals(voiceName) || "utautts-zh".equals(voiceName)
                || "utautts-en".equals(voiceName)
                ? TextToSpeech.SUCCESS : TextToSpeech.ERROR;
    }

    @Override
    public int onLoadVoice(String voiceName) {
        if ("utautts-zh".equals(voiceName)) {
            lastLanguage = "zho";
            return TextToSpeech.SUCCESS;
        }
        if ("utautts-en".equals(voiceName)) {
            lastLanguage = "eng";
            return TextToSpeech.SUCCESS;
        }
        if ("utautts-ja".equals(voiceName)) {
            lastLanguage = "jpn";
            return TextToSpeech.SUCCESS;
        }
        return TextToSpeech.ERROR;
    }

    private static Voice voice(String name, Locale locale) {
        if (Build.VERSION.SDK_INT < 21) {
            return null;
        }
        return new Voice(name, locale, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL,
                false, new HashSet<String>());
    }

    @Override
    protected int onIsLanguageAvailable(String lang, String country, String variant) {
        String code = lang == null ? "" : lang.toLowerCase(Locale.ROOT);
        if (code.equals("jpn") || code.equals("ja")
                || code.equals("zho") || code.equals("zh") || code.equals("cmn")
                || code.equals("eng") || code.equals("en")) {
            return TextToSpeech.LANG_COUNTRY_AVAILABLE;
        }
        return TextToSpeech.LANG_NOT_SUPPORTED;
    }

    @Override
    protected int onLoadLanguage(String lang, String country, String variant) {
        int result = onIsLanguageAvailable(lang, country, variant);
        if (result != TextToSpeech.LANG_NOT_SUPPORTED && lang != null && !lang.isEmpty()) {
            lastLanguage = lang;
        }
        return result;
    }

    @Override
    protected void onStop() {
        stopRequested = true;
    }

    @Override
    protected void onSynthesizeText(SynthesisRequest request, SynthesisCallback callback) {
        String text = request.getText() == null ? "" : request.getText().toString();
        if (text.trim().isEmpty()) {
            callback.error(TextToSpeech.ERROR_SYNTHESIS);
            return;
        }
        String language = request.getLanguage();
        String[] plan = planFor(language, request.getCountry(), request.getVariant(), text);
        lastLanguage = language == null || language.isEmpty() ? plan[0] : language;

        stopRequested = false;
        int sampleRate = 0;
        int channels = 0;
        boolean started = false;
        try {
            Engine runtime = ensureEngine();
            String bankId = selectedBankId(runtime);
            File dir = new File(getCacheDir(), "tts");
            if (!dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("cannot create " + dir);
            }

            // 引擎单次限制 500 字符，按句子打包，避免长段落被拒绝。
            for (String chunk : splitForEngine(text, 450)) {
                if (stopRequested) {
                    if (!started) {
                        callback.error(TextToSpeech.ERROR_SYNTHESIS);
                    }
                    return;
                }
                File wav = new File(dir, "utt_" + System.nanoTime() + ".wav");
                try {
                    JSONObject synth = new JSONObject();
                    synth.put("text", chunk);
                    synth.put("language", plan[0]);
                    synth.put("phonemizer", plan[1]);
                    if (bankId != null && !bankId.isEmpty()) {
                        synth.put("voicebank_id", bankId);
                    }
                    synth.put("method", "waveform-synthesis");
                    synth.put("output_path", wav.getAbsolutePath());
                    synth.put("settings", SynthSettings.load(this).toJson());
                    if ("ja-zh".equals(plan[1]) || "zh-cvvc".equals(plan[1])) {
                        // 与对话页一致：日语声库唱中文时关闭自动语调
                        synth.put("apply_pitch", false);
                    }
                    String modelId = selectedModelId(runtime);
                    if (modelId != null) {
                        synth.put("model_id", modelId);
                    }

                    JSONObject response = callOk(runtime, "synthesize", synth.toString());
                    JSONObject result = response.getJSONObject("result");
                    String output = result.optString("output_path", wav.getAbsolutePath());
                    File played = new File(output);
                    if (!played.isFile()) {
                        throw new IOException("no audio: " + output);
                    }

                    WavInfo info = readWav(played);
                    if (!started) {
                        sampleRate = info.sampleRate;
                        channels = info.channels;
                        int code = callback.start(sampleRate, AudioFormat.ENCODING_PCM_16BIT, channels);
                        if (code != TextToSpeech.SUCCESS) {
                            return;
                        }
                        started = true;
                    } else if (info.sampleRate != sampleRate || info.channels != channels) {
                        throw new IOException("chunk format changed");
                    }
                    streamPcm(played, info, callback);
                } finally {
                    //noinspection ResultOfMethodCallIgnored
                    wav.delete();
                }
            }
            if (!started) {
                callback.error(TextToSpeech.ERROR_SYNTHESIS);
            } else {
                callback.done();
            }
        } catch (Throwable error) {
            callback.error(TextToSpeech.ERROR_SYNTHESIS);
        }
    }

    /** 按句号等边界攒批，单批不超过 maxRunes；超长单句硬切。 */
    private static java.util.List<String> splitForEngine(String text, int maxRunes) {
        java.util.List<String> result = new java.util.ArrayList<>();
        String[] sentences = text.split("(?<=[。！？!?；;\\n])");
        StringBuilder current = new StringBuilder();
        for (String sentence : sentences) {
            if (sentence.isEmpty()) {
                continue;
            }
            if (runeLength(sentence) > maxRunes) {
                if (current.length() > 0) {
                    result.add(current.toString());
                    current.setLength(0);
                }
                int offset = 0;
                while (offset < sentence.length()) {
                    int end = sentence.offsetByCodePoints(offset,
                            Math.min(maxRunes, sentence.codePointCount(offset, sentence.length())));
                    result.add(sentence.substring(offset, end));
                    offset = end;
                }
                continue;
            }
            if (current.length() > 0 && runeLength(current.toString()) + runeLength(sentence) > maxRunes) {
                result.add(current.toString());
                current.setLength(0);
            }
            current.append(sentence);
        }
        if (current.length() > 0) {
            result.add(current.toString());
        }
        return result;
    }

    private static int runeLength(String text) {
        return text.codePointCount(0, text.length());
    }

    // ------------------------------------------------------------------
    // 引擎与声库
    // ------------------------------------------------------------------

    private Engine ensureEngine() throws Exception {
        synchronized (engineLock) {
            if (engine != null) {
                return engine;
            }
            // 与对话页 / 编辑页共用 EngineRuntime 的共享实例：
            // TTS 服务与界面在同一进程，若各自再 new Engine 会同时驻留两份模型，
            // 低内存机型上很容易 OOM，表现为系统 TTS“完全没声音”。
            engine = EngineRuntime.acquire(this);
            engineAcquired = true;
            return engine;
        }
    }

    private String selectedBankId(Engine runtime) throws JSONException {
        AppPrefs prefs = AppPrefs.load(this);
        if (prefs.ttsBankId != null && !prefs.ttsBankId.isEmpty()) {
            return prefs.ttsBankId;
        }
        if (defaultBankId != null) {
            return defaultBankId;
        }
        JSONObject response = callOk(runtime, "voicebanks", null);
        JSONArray list = response.getJSONObject("result").optJSONArray("voicebanks");
        if (list != null && list.length() > 0) {
            defaultBankId = list.getJSONObject(0).optString("id");
        }
        return defaultBankId;
    }

    private String selectedModelId(Engine runtime) throws JSONException {
        String configured = AppPrefs.load(this).modelId;
        if (configured != null && !configured.isEmpty()) {
            return configured;
        }
        JSONObject response = callOk(runtime, "models", null);
        JSONArray list = response.getJSONObject("result").optJSONArray("models");
        if (list != null && list.length() > 0) {
            String id = list.getJSONObject(0).optString("id");
            return id.isEmpty() ? null : id;
        }
        return null;
    }

    private static JSONObject callOk(Engine runtime, String method, String request) throws JSONException {
        String raw = EngineRuntime.call(runtime, method, request);
        if (raw == null) {
            throw new JSONException(method + ": no response");
        }
        JSONObject envelope = new JSONObject(raw);
        if (!envelope.optBoolean("ok", false)) {
            throw new IllegalStateException(envelope.optString("error", "unknown error"));
        }
        return envelope;
    }

    private String[] planFor(String language, String country, String variant, String text) {
        String code = language == null ? "" : language.toLowerCase(Locale.ROOT);
        if (code.equals("jpn") || code.equals("ja")) {
            return new String[]{"ja", "ja-kana"};
        }
        if (code.equals("zho") || code.equals("zh") || code.equals("cmn")) {
            return new String[]{"zh", "zh-cvvc"};
        }
        if (code.equals("eng") || code.equals("en")) {
            return new String[]{"en", "en-arpasing"};
        }
        if (containsKana(text)) {
            return new String[]{"ja", "ja-kana"};
        }
        if (containsHan(text)) {
            return new String[]{"zh", "zh-cvvc"};
        }
        if (containsLatin(text)) {
            return new String[]{"en", "en-arpasing"};
        }
        return new String[]{"ja", "ja-kana"};
    }

    private static boolean containsKana(String text) {
        for (char c : text.toCharArray()) {
            if ((c >= '\u3040' && c <= '\u30FF')) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsHan(String text) {
        for (char c : text.toCharArray()) {
            if (c >= '\u4E00' && c <= '\u9FFF') {
                return true;
            }
        }
        return false;
    }

    private static boolean containsLatin(String text) {
        for (char c : text.toCharArray()) {
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // WAV → PCM
    // ------------------------------------------------------------------

    private static final class WavInfo {
        int sampleRate;
        int channels;
        long dataOffset;
        long dataLength;
    }

    private static WavInfo readWav(File file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            if (length < 44) {
                throw new IOException("wav too short");
            }
            WavInfo info = new WavInfo();
            int format = 0;
            int bits = 0;
            raf.seek(12);
            while (raf.getFilePointer() + 8 <= length) {
                String id = readFourCC(raf);
                int size = readIntLE(raf);
                long chunkStart = raf.getFilePointer();
                if (id.equals("fmt ") && size >= 16) {
                    format = readUnsignedShortLE(raf);
                    info.channels = readUnsignedShortLE(raf);
                    info.sampleRate = readIntLE(raf);
                    raf.skipBytes(6); // byteRate(4) + blockAlign(2)
                    bits = readUnsignedShortLE(raf);
                } else if (id.equals("data")) {
                    info.dataOffset = chunkStart;
                    info.dataLength = Math.min(size, length - chunkStart);
                }
                long next = chunkStart + size + (size & 1);
                if (next <= chunkStart || next > length) {
                    break;
                }
                raf.seek(next);
                if (format != 0 && info.dataOffset != 0) {
                    break;
                }
            }
            if (format != 1 || bits != 16 || info.channels <= 0 || info.sampleRate <= 0
                    || info.dataOffset <= 0 || info.dataLength <= 0) {
                throw new IOException("unsupported wav: fmt=" + format + " bits=" + bits);
            }
            return info;
        }
    }

    private void streamPcm(File file, WavInfo info, SynthesisCallback callback) throws IOException {
        int frameSize = info.channels * 2;
        int bufferSize = Math.max(frameSize, 4096 / frameSize * frameSize);
        byte[] buffer = new byte[bufferSize];
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(info.dataOffset);
            long remaining = info.dataLength;
            while (remaining > 0) {
                if (stopRequested) {
                    return;
                }
                int want = (int) Math.min(buffer.length, remaining);
                int read = raf.read(buffer, 0, want);
                if (read <= 0) {
                    break;
                }
                int aligned = read - (read % frameSize);
                if (aligned > 0) {
                    callback.audioAvailable(buffer, 0, aligned);
                }
                remaining -= read;
            }
        }
    }

    private static String readFourCC(RandomAccessFile raf) throws IOException {
        byte[] bytes = new byte[4];
        raf.readFully(bytes);
        return new String(bytes, java.nio.charset.StandardCharsets.US_ASCII);
    }

    private static int readUnsignedShortLE(RandomAccessFile raf) throws IOException {
        int lo = raf.readUnsignedByte();
        int hi = raf.readUnsignedByte();
        return lo | (hi << 8);
    }

    private static int readIntLE(RandomAccessFile raf) throws IOException {
        int b0 = raf.readUnsignedByte();
        int b1 = raf.readUnsignedByte();
        int b2 = raf.readUnsignedByte();
        int b3 = raf.readUnsignedByte();
        return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
    }

    @Override
    public void onDestroy() {
        synchronized (engineLock) {
            if (engineAcquired) {
                EngineRuntime.release();
                engineAcquired = false;
            }
            engine = null;
        }
        super.onDestroy();
    }
}
