package org.utautts.mobile;

import android.content.Context;
import android.net.Uri;
import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * 声庫インストールの補助。ZIP の解凍そのものはエンジン側 installVoicebank
 * （OpenUtau の VoicebankInstaller 相当：単一ルート判定・ZipSlip 防止・Shift-JIS ファイル名）に任せ、
 * ここでは (1) SAF の URI を実ファイルへコピー (2) フォルダ取り込み
 * (3) OpenUtau が解凍後に行う character.txt / character.yaml の補完 を担当する。
 */
public final class VoicebankInstaller {

    public interface Progress {
        void onProgress(int percent, String label);
    }

    private VoicebankInstaller() {
    }

    /** SAF の表示名（元のファイル名）を取得する。 */
    public static String displayName(Context context, Uri uri) {
        try (android.database.Cursor cursor = context.getContentResolver().query(
                uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && !name.isEmpty()) {
                    return name;
                }
            }
        } catch (Exception ignored) {
            // fall through
        }
        String last = uri.getLastPathSegment();
        return last == null ? "voicebank.zip" : last;
    }

    /** 拡張子を落とし、安全なファイル名にする。 */
    public static String baseName(String fileName) {
        String name = fileName == null ? "" : fileName;
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return sanitize(name);
    }

    /** content:// の ZIP を cache へコピーする（ZipFile は実ファイルしか読めないため）。 */
    public static File copyToCache(Context context, Uri uri, File target, Progress progress) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("mkdirs failed: " + parent);
        }
        try (InputStream input = context.getContentResolver().openInputStream(uri);
             OutputStream output = new FileOutputStream(target)) {
            if (input == null) {
                throw new IOException("cannot open " + uri);
            }
            byte[] buffer = new byte[1 << 16];
            long total = -1;
            try {
                android.database.Cursor cursor = context.getContentResolver().query(
                        uri, new String[]{android.provider.OpenableColumns.SIZE}, null, null, null);
                if (cursor != null) {
                    if (cursor.moveToFirst()) {
                        total = cursor.getLong(0);
                    }
                    cursor.close();
                }
            } catch (Exception ignored) {
                // サイズ不明でもコピーは続行する
            }
            long copied = 0;
            int read;
            while ((read = input.read(buffer)) > 0) {
                output.write(buffer, 0, read);
                copied += read;
                if (progress != null && total > 0) {
                    progress.onProgress((int) Math.min(99, copied * 100 / total), target.getName());
                }
            }
        }
        return target;
    }

    /**
     * OpenUtau のインストーラが解凍後に行う補完処理。
     * ルートに character.txt が無ければ作り、character.yaml が無ければ
     * text_encoding / singer_type を書く。UTAU の古い声庫は character.txt だけ、
     * あるいは何も持たないことが多いため、名前がフォルダ名に落ちないようにする。
     */
    public static void postProcess(File directory) throws IOException {
        if (directory == null || !directory.isDirectory()) {
            return;
        }
        String displayName = directory.getName();

        File characterTxt = new File(directory, "character.txt");
        if (!characterTxt.isFile()) {
            try (FileOutputStream out = new FileOutputStream(characterTxt)) {
                out.write(("name=" + displayName + "\n").getBytes("UTF-8"));
            }
        }

        File characterYaml = new File(directory, "character.yaml");
        if (!characterYaml.isFile()) {
            try (FileOutputStream out = new FileOutputStream(characterYaml)) {
                out.write("text_encoding: UTF-8\nsinger_type: utau\n".getBytes("UTF-8"));
            }
        }
    }

    /** フォルダー（SAF ツリー）を voiceDir 配下へ再帰コピーする。 */
    public static String copyTree(Context context, Uri treeUri, File voiceDir, Progress progress) throws IOException {
        DocumentFile root = DocumentFile.fromTreeUri(context, treeUri);
        if (root == null || !root.isDirectory()) {
            throw new IOException("not a directory: " + treeUri);
        }
        String baseName = sanitize(root.getName());
        String installedName = uniqueName(voiceDir, baseName);
        File destination = new File(voiceDir, installedName);
        if (!destination.mkdirs()) {
            throw new IOException("cannot create " + destination);
        }

        int total = countFiles(root);
        int[] done = new int[]{0};
        copyDirectory(context, root, destination, total, done, progress);
        postProcess(destination);
        return installedName;
    }

    private static void copyDirectory(Context context, DocumentFile source, File destination,
                                      int total, int[] done, Progress progress) throws IOException {
        DocumentFile[] children = source.listFiles();
        if (children == null) {
            return;
        }
        for (DocumentFile child : children) {
            String name = child.getName();
            if (name == null) {
                continue;
            }
            if (name.equals("install.txt") || name.equals(".DS_Store")) {
                continue;
            }
            if (child.isDirectory()) {
                File dir = new File(destination, name);
                if (!dir.isDirectory() && !dir.mkdirs()) {
                    throw new IOException("cannot create " + dir);
                }
                copyDirectory(context, child, dir, total, done, progress);
                continue;
            }
            File file = new File(destination, name);
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new IOException("cannot create " + parent);
            }
            try (InputStream input = context.getContentResolver().openInputStream(child.getUri());
                 OutputStream output = new FileOutputStream(file)) {
                if (input == null) {
                    throw new IOException("cannot open " + child.getUri());
                }
                byte[] buffer = new byte[1 << 16];
                int read;
                while ((read = input.read(buffer)) > 0) {
                    output.write(buffer, 0, read);
                }
            }
            done[0]++;
            if (progress != null) {
                int percent = total > 0 ? (int) ((long) done[0] * 100 / total) : 0;
                progress.onProgress(Math.min(percent, 99), name);
            }
        }
    }

    private static int countFiles(DocumentFile directory) {
        int count = 0;
        DocumentFile[] children = directory.listFiles();
        if (children == null) {
            return 0;
        }
        for (DocumentFile child : children) {
            if (child.isDirectory()) {
                count += countFiles(child);
            } else if (child.getName() != null && !child.getName().equals("install.txt")) {
                count++;
            }
        }
        return count;
    }

    /** 既存名と衝突したら "name (2)" のように採番する。 */
    public static String uniqueName(File voiceDir, String base) {
        String name = sanitize(base);
        File candidate = new File(voiceDir, name);
        if (!candidate.exists()) {
            return name;
        }
        for (int index = 2; index < 1000; index++) {
            String next = name + " (" + index + ")";
            if (!new File(voiceDir, next).exists()) {
                return next;
            }
        }
        return name + " (" + System.currentTimeMillis() + ")";
    }

    /** フォルダー名に使えない文字を落とす（Windows 由来の声庫名対策）。 */
    public static String sanitize(String value) {
        if (value == null) {
            return "Voicebank";
        }
        String cleaned = value.trim();
        StringBuilder builder = new StringBuilder(cleaned.length());
        for (int index = 0; index < cleaned.length(); index++) {
            char ch = cleaned.charAt(index);
            if (ch < 0x20 || ch == '/' || ch == '\\' || ch == ':' || ch == '*'
                    || ch == '?' || ch == '"' || ch == '<' || ch == '>' || ch == '|') {
                builder.append('_');
            } else {
                builder.append(ch);
            }
        }
        String result = builder.toString().trim();
        while (result.endsWith(".")) {
            result = result.substring(0, result.length() - 1).trim();
        }
        if (result.isEmpty() || result.equals(".") || result.equals("..")) {
            return "Voicebank";
        }
        if (result.length() > 64) {
            result = result.substring(0, 64);
        }
        return String.format(Locale.ROOT, "%s", result);
    }
}
