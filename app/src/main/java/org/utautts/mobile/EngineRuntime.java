package org.utautts.mobile;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 引擎运行时目录与首次数据解压的共用实现。
 *
 * 主界面、单句模式和 Android TTS 服务都要启动同一个 Go 引擎，所以把
 * “data.zip 解到 files/data、生成 engine config” 收在这里，避免三份拷贝各写一套。
 */
public final class EngineRuntime {
    private static final String ASSET_ZIP = "data.zip";
    private static final String DATA_VERSION = "1";
    private static final String VERSION_MARKER = "data-version.txt";
    private static final Object LOCK = new Object();

    public interface Listener {
        /** 已解压的文件数；在后台线程调用。 */
        void onFiles(int count);
    }

    private EngineRuntime() {
    }

    public static File dataDir(Context context) {
        return new File(context.getFilesDir(), "data");
    }

    public static File voiceDir(Context context) {
        return new File(dataDir(context), "voice");
    }

    public static boolean isReady(Context context) {
        return new File(dataDir(context), VERSION_MARKER).isFile();
    }

    /** 首次启动（或 assets 版本变化）时把 data.zip 解到 files/data。 */
    public static void ensureData(Context context, Listener listener) throws Exception {
        synchronized (LOCK) {
            File dataDir = dataDir(context);
            if (new File(dataDir, VERSION_MARKER).isFile()) {
                return;
            }
            File staging = new File(context.getFilesDir(), "data.tmp");
            deleteRecursively(staging);
            if (!staging.mkdirs()) {
                throw new IOException("cannot create " + staging);
            }
            try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(
                    context.getAssets().open(ASSET_ZIP), 1 << 16))) {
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
                    if (listener != null && files % 200 == 0) {
                        listener.onFiles(files);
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
    }

    /** Go 引擎启动参数：字典、WORLD/Open JTalk 动态库、模型目录、缓存目录。 */
    public static JSONObject buildConfig(Context context) throws JSONException {
        Context app = context.getApplicationContext();
        File dataDir = dataDir(app);
        JSONObject config = new JSONObject();
        config.put("voice_dir", voiceDir(app).getAbsolutePath());
        config.put("openjtalk_dictionary",
                new File(dataDir, "runtime/open_jtalk_dic_utf_8-1.11").getAbsolutePath());
        config.put("openjtalk_path", new File(app.getApplicationInfo().nativeLibraryDir,
                "libutautts-openjtalk-engine.so").getAbsolutePath());
        config.put("world_engine_path", new File(app.getApplicationInfo().nativeLibraryDir,
                "libutautts-world-engine.so").getAbsolutePath());
        JSONArray modelDirs = new JSONArray();
        modelDirs.put(new File(dataDir, "models").getAbsolutePath());
        config.put("model_directories", modelDirs);
        config.put("temp_dir", new File(app.getCacheDir(), "tmp").getAbsolutePath());
        config.put("cache_dir", app.getCacheDir().getAbsolutePath());
        return config;
    }

    // ------------------------------------------------------------------
    // 共享引擎：对话页与编辑页共用一个实例，避免两份模型/词典同时驻留
    // ------------------------------------------------------------------

    private static final Object ENGINE_LOCK = new Object();
    private static final Object CALL_LOCK = new Object();
    private static Engine sharedEngine;
    private static int sharedRefs;

    public static Engine acquire(Context context) throws Exception {
        synchronized (ENGINE_LOCK) {
            ensureData(context, null);
            if (sharedEngine == null) {
                sharedEngine = new Engine(buildConfig(context).toString());
            }
            sharedRefs++;
            return sharedEngine;
        }
    }

    public static void release() {
        Engine closing = null;
        synchronized (ENGINE_LOCK) {
            if (sharedRefs > 0) {
                sharedRefs--;
            }
            if (sharedRefs == 0 && sharedEngine != null) {
                closing = sharedEngine;
                sharedEngine = null;
            }
        }
        if (closing != null) {
            closing.close();
        }
    }

    /** Go 引擎不是并发安全的，所有 Activity 的调用都串行化。 */
    public static String call(Engine engine, String method, String requestJson) {
        synchronized (CALL_LOCK) {
            return engine.call(method, requestJson);
        }
    }

    public static void deleteRecursively(File file) {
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
}
