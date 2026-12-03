package org.utautts.mobile;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import androidx.documentfile.provider.DocumentFile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 声库安装辅助。
 *
 * ZIP 的「文件名编码」和「文本编码」由用户在导入时选择（参考 OpenUtau 的
 * 声库安装对话框）：ZIP 条目名用所选字符集解码，文本文件统一转成 UTF-8 写入，
 * 并在 character.yaml 里把 text_encoding 标成 UTF-8。这样 Go 引擎和 OpenUtau
 * 都能正确读取，不再依赖 zip.File.NonUTF8 的自动猜测。
 */
public final class VoicebankInstaller {

    public interface Progress {
        void onProgress(int percent, String label);
    }

    /**
     * 编码选项。AUTO 表示按 ZIP 的 UTF-8 标志 / BOM / 严格 UTF-8 检测来自动判断；
     * UTF8 与 SHIFT_JIS 表示用户明确指定。
     */
    public enum Encoding {
        AUTO("auto"),
        UTF8("utf-8"),
        SHIFT_JIS("shift_jis");

        public final String id;

        Encoding(String id) {
            this.id = id;
        }

        public static Encoding fromId(String id) {
            if (id == null) {
                return AUTO;
            }
            for (Encoding encoding : values()) {
                if (encoding.id.equalsIgnoreCase(id)) {
                    return encoding;
                }
            }
            return AUTO;
        }

        public Charset charset() {
            return this == SHIFT_JIS ? Charset.forName("Shift_JIS") : StandardCharsets.UTF_8;
        }
    }

    private VoicebankInstaller() {
    }

    /** SAF 的显示名（原文件名）。 */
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

    /** 去掉扩展名并做安全化。 */
    public static String baseName(String fileName) {
        String name = fileName == null ? "" : fileName;
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return sanitize(name);
    }

    /** 把 content:// ZIP 复制到 cache（ZipFile 只接受真实文件）。 */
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
            try (android.database.Cursor cursor = context.getContentResolver().query(
                    uri, new String[]{android.provider.OpenableColumns.SIZE}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    total = cursor.getLong(0);
                }
            } catch (Exception ignored) {
                // 大小未知也继续
            }
            long copied = 0;
            int read;
            while ((read = input.read(buffer)) > 0) {
                output.write(buffer, 0, read);
                copied += read;
                if (progress != null && total > 0) {
                    progress.onProgress((int) Math.min(40, copied * 40 / total), target.getName());
                }
            }
        }
        return target;
    }

    /**
     * 解压 ZIP 并安装到 voiceDir 下，返回安装后的目录名。
     * 这里在 Java 侧完成解压，是因为引擎的 installVoicebank 只接受 zip_path，
     * 没有文件名编码 / 文本编码参数；Android 端需要把用户选择落实。
     */
    public static String installArchive(Context context, Uri uri, File voiceDir,
                                        Encoding fileNameEncoding, Encoding textEncoding,
                                        Progress progress) throws IOException {
        String display = displayName(context, uri);
        File imports = new File(context.getCacheDir(), "imports");
        if (!imports.isDirectory() && !imports.mkdirs()) {
            throw new IOException("cannot create " + imports);
        }
        File cache = new File(imports, baseName(display) + ".zip");
        try {
            copyToCache(context, uri, cache, progress);
            return extractArchive(cache, baseName(display), voiceDir, fileNameEncoding, textEncoding, progress);
        } finally {
            //noinspection ResultOfMethodCallIgnored
            cache.delete();
        }
    }

    /** 从真实 ZIP 文件安装；供导入流程与测试复用。 */
    public static String extractArchive(File zipFile, String defaultName, File voiceDir,
                                        Encoding fileNameEncoding, Encoding textEncoding,
                                        Progress progress) throws IOException {
        if (!voiceDir.isDirectory() && !voiceDir.mkdirs()) {
            throw new IOException("cannot create " + voiceDir);
        }
        File staging = new File(voiceDir, ".install-" + System.currentTimeMillis());
        if (!staging.mkdirs()) {
            throw new IOException("cannot create " + staging);
        }
        try {
            int total = countZipEntries(zipFile, fileNameEncoding);
            int[] done = new int[]{0};
            unpack(zipFile, staging, fileNameEncoding, textEncoding, total, done, progress);

            File root = findVoicebankRoot(staging);
            if (root == null) {
                root = staging;
            }
            String base = root.equals(staging) ? sanitize(defaultName) : sanitize(root.getName());
            String installedName = uniqueName(voiceDir, base);
            File destination = new File(voiceDir, installedName);
            if (!moveTree(root, destination)) {
                throw new IOException("cannot move voicebank to " + destination);
            }
            postProcess(destination);
            return installedName;
        } finally {
            deleteTree(staging);
        }
    }

    private static int countZipEntries(File file, Encoding encoding) throws IOException {
        try (ZipFile zip = openZip(file, encoding, false)) {
            return zip.size();
        }
    }

    /**
     * 打开 ZIP。API 24 起才支持带 Charset 的 ZipFile 构造器；低版本退回平台默认
     * （通常按 UTF-8 / ZIP 标志解码）。显式 Shift-JIS 在低版本上只能尽量解码。
     */
    private static ZipFile openZip(File file, Encoding encoding, boolean forceShiftJis) throws IOException {
        if (Build.VERSION.SDK_INT >= 24) {
            Charset charset = forceShiftJis ? Charset.forName("Shift_JIS") : encoding.charset();
            if (encoding == Encoding.AUTO && !forceShiftJis) {
                return new ZipFile(file);
            }
            return new ZipFile(file, charset);
        }
        return new ZipFile(file);
    }

    private static void unpack(File zipFile, File staging, Encoding fileNameEncoding,
                               Encoding textEncoding, int total, int[] done,
                               Progress progress) throws IOException {
        ZipFile zip = openZip(zipFile, fileNameEncoding, false);
        try {
            if (fileNameEncoding == Encoding.AUTO && hasBrokenNames(zip)) {
                zip.close();
                zip = openZip(zipFile, fileNameEncoding, true);
            }
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name == null || name.isEmpty()) {
                    continue;
                }
                // 跳过 macOS 资源分叉和 UTAU 安装残留
                String normalized = name.replace('\\', '/');
                if (normalized.startsWith("__MACOSX/") || normalized.endsWith("/.DS_Store")
                        || normalized.equals(".DS_Store") || normalized.equals("install.txt")) {
                    continue;
                }
                File target = safeChild(staging, normalized);
                if (entry.isDirectory()) {
                    if (!target.isDirectory() && !target.mkdirs()) {
                        throw new IOException("cannot create " + target);
                    }
                    continue;
                }
                File parent = target.getParentFile();
                if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                    throw new IOException("cannot create " + parent);
                }
                try (InputStream input = zip.getInputStream(entry);
                     FileOutputStream output = new FileOutputStream(target)) {
                    byte[] buffer = new byte[1 << 16];
                    int read;
                    while ((read = input.read(buffer)) > 0) {
                        output.write(buffer, 0, read);
                    }
                }
                if (isTextFile(normalized)) {
                    normalizeTextFile(target, textEncoding);
                }
                done[0]++;
                if (progress != null) {
                    int percent = 40 + (total > 0 ? (int) ((long) done[0] * 55 / total) : 0);
                    progress.onProgress(Math.min(percent, 95), target.getName());
                }
            }
        } finally {
            zip.close();
        }
    }

    private static boolean hasBrokenNames(ZipFile zip) {
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            String name = entries.nextElement().getName();
            if (name != null && name.indexOf('\uFFFD') >= 0) {
                return true;
            }
        }
        return false;
    }

    /** 防止 ZipSlip：解析后的路径必须仍在 staging 下。 */
    private static File safeChild(File root, String name) throws IOException {
        File file = new File(root, name);
        String rootPath = root.getCanonicalPath();
        String filePath = file.getCanonicalPath();
        if (!filePath.equals(rootPath) && !filePath.startsWith(rootPath + File.separator)) {
            throw new IOException("zip entry escapes root: " + name);
        }
        return file;
    }

    private static boolean isTextFile(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".txt") || lower.endsWith(".ini") || lower.endsWith(".yaml")
                || lower.endsWith(".yml") || lower.endsWith(".csv") || lower.endsWith(".lab")
                || lower.endsWith(".ustx") || lower.endsWith(".json");
    }

    /** 按用户选择的源编码解码文本，再统一写成无 BOM 的 UTF-8。 */
    private static void normalizeTextFile(File file, Encoding encoding) throws IOException {
        byte[] bytes;
        try (FileInputStream input = new FileInputStream(file)) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[1 << 16];
            int read;
            while ((read = input.read(chunk)) > 0) {
                buffer.write(chunk, 0, read);
            }
            bytes = buffer.toByteArray();
        }
        Encoding source = encoding;
        if (source == Encoding.AUTO) {
            source = detectTextEncoding(bytes);
        }
        String text;
        try {
            text = new String(bytes, source.charset());
        } catch (Exception error) {
            text = new String(bytes, StandardCharsets.UTF_8);
        }
        // 去掉 UTF-8 BOM；再以 UTF-8 写回
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static Encoding detectTextEncoding(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF
                && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            return Encoding.UTF8;
        }
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            decoder.decode(java.nio.ByteBuffer.wrap(bytes));
            return Encoding.UTF8;
        } catch (Exception ignored) {
            // 不是合法 UTF-8：UTAU 老声库绝大多数是 Shift-JIS
            return Encoding.SHIFT_JIS;
        }
    }

    /** 找最浅的 oto.ini / character.txt / dsconfig.yaml 所在目录。 */
    private static File findVoicebankRoot(File staging) {
        List<File> hits = new ArrayList<>();
        collectRoots(staging, hits, 0);
        File best = null;
        int bestDepth = Integer.MAX_VALUE;
        for (File hit : hits) {
            int depth = relativeDepth(staging, hit);
            if (depth < bestDepth) {
                bestDepth = depth;
                best = hit;
            }
        }
        return best;
    }

    private static void collectRoots(File directory, List<File> hits, int depth) {
        if (depth > 4) {
            return;
        }
        File[] children = directory.listFiles();
        if (children == null) {
            return;
        }
        boolean marker = new File(directory, "oto.ini").isFile()
                || new File(directory, "character.txt").isFile()
                || new File(directory, "dsconfig.yaml").isFile();
        if (marker) {
            hits.add(directory);
        }
        for (File child : children) {
            if (child.isDirectory() && !child.getName().startsWith(".")) {
                collectRoots(child, hits, depth + 1);
            }
        }
    }

    private static int relativeDepth(File root, File child) {
        String rootPath = root.getAbsolutePath();
        String childPath = child.getAbsolutePath();
        if (!childPath.startsWith(rootPath)) {
            return Integer.MAX_VALUE;
        }
        String rest = childPath.substring(rootPath.length());
        int depth = 0;
        for (int index = 0; index < rest.length(); index++) {
            if (rest.charAt(index) == File.separatorChar) {
                depth++;
            }
        }
        return depth;
    }

    private static boolean moveTree(File source, File destination) throws IOException {
        if (source.renameTo(destination)) {
            return true;
        }
        if (!destination.mkdirs()) {
            return false;
        }
        return copyTree(source, destination);
    }

    private static boolean copyTree(File source, File destination) throws IOException {
        File[] children = source.listFiles();
        if (children == null) {
            return false;
        }
        for (File child : children) {
            File target = new File(destination, child.getName());
            if (child.isDirectory()) {
                if (!target.mkdirs() && !target.isDirectory()) {
                    return false;
                }
                if (!copyTree(child, target)) {
                    return false;
                }
            } else {
                try (InputStream input = new FileInputStream(child);
                     OutputStream output = new FileOutputStream(target)) {
                    byte[] buffer = new byte[1 << 16];
                    int read;
                    while ((read = input.read(buffer)) > 0) {
                        output.write(buffer, 0, read);
                    }
                }
            }
        }
        return true;
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteTree(child);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    /**
     * 解压后的补全：缺 character.txt / character.yaml 时创建，
     * 已有 character.yaml 也把 text_encoding 改成 UTF-8（文本已在上面转码）。
     */
    public static void postProcess(File directory) throws IOException {
        if (directory == null || !directory.isDirectory()) {
            return;
        }
        String displayName = directory.getName();

        File characterTxt = new File(directory, "character.txt");
        if (!characterTxt.isFile()) {
            try (FileOutputStream out = new FileOutputStream(characterTxt)) {
                out.write(("name=" + displayName + "\n").getBytes(StandardCharsets.UTF_8));
            }
        }

        File characterYaml = new File(directory, "character.yaml");
        String yaml;
        if (characterYaml.isFile()) {
            byte[] bytes;
            try (FileInputStream input = new FileInputStream(characterYaml)) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[1 << 16];
                int read;
                while ((read = input.read(chunk)) > 0) {
                    buffer.write(chunk, 0, read);
                }
                bytes = buffer.toByteArray();
            }
            // 上面已把所有文本转成 UTF-8；这里再按 UTF-8 读一次即可
            yaml = new String(bytes, StandardCharsets.UTF_8);
            yaml = yaml.replaceAll("(?m)^text_encoding:.*$", "text_encoding: UTF-8");
            if (!yaml.contains("text_encoding:")) {
                if (!yaml.endsWith("\n")) {
                    yaml += "\n";
                }
                yaml += "text_encoding: UTF-8\n";
            }
        } else {
            yaml = "text_encoding: UTF-8\nsinger_type: utau\n";
        }
        try (FileOutputStream out = new FileOutputStream(characterYaml)) {
            out.write(yaml.getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * 外部「歌手文件夹」取り込み（OpenUtau の Singers フォルダ相当）。
     *
     * 選択したフォルダ自身、またはその下の oto.ini / character.txt / dsconfig.yaml
     * を持つフォルダを 1 人の歌手とみなし、voiceDir 配下へコピーする。
     * 既に同名フォルダがある場合は再コピーせずスキップする（起動時再スキャンで
     * 重複しないようにするため）。戻り値は今回新規に取り込んだ歌手名。
     */
    public static List<String> importSingerTree(Context context, Uri treeUri, File voiceDir,
                                                Progress progress) throws IOException {
        DocumentFile root = DocumentFile.fromTreeUri(context, treeUri);
        if (root == null || !root.isDirectory()) {
            throw new IOException("not a directory: " + treeUri);
        }
        if (!voiceDir.isDirectory() && !voiceDir.mkdirs()) {
            throw new IOException("cannot create " + voiceDir);
        }

        List<DocumentFile> singers = new ArrayList<>();
        collectSingerRoots(root, singers, 0);
        if (singers.isEmpty()) {
            throw new IOException("no singer folder found (need oto.ini / character.txt / dsconfig.yaml)");
        }

        int total = 0;
        for (DocumentFile singer : singers) {
            total += countFiles(singer);
        }
        int[] done = new int[]{0};
        List<String> imported = new ArrayList<>();
        for (DocumentFile singer : singers) {
            String name = sanitize(singer.getName());
            File destination = new File(voiceDir, name);
            if (destination.exists()) {
                // 既存歌手：外部フォルダを再スキャンしても重複コピーしない
                done[0] += countFiles(singer);
                if (progress != null) {
                    int percent = total > 0 ? (int) ((long) done[0] * 100 / total) : 99;
                    progress.onProgress(Math.min(percent, 99), name);
                }
                continue;
            }
            if (!destination.mkdirs()) {
                throw new IOException("cannot create " + destination);
            }
            copyDirectory(context, singer, destination, total, done, progress);
            postProcess(destination);
            imported.add(name);
        }
        return imported;
    }

    /** 歌手フォルダ自身、または子孫の singer root を集める。 */
    private static void collectSingerRoots(DocumentFile directory, List<DocumentFile> out, int depth) {
        if (directory == null || !directory.isDirectory() || depth > 5) {
            return;
        }
        if (isSingerRoot(directory)) {
            out.add(directory);
            return;
        }
        DocumentFile[] children = directory.listFiles();
        if (children == null) {
            return;
        }
        for (DocumentFile child : children) {
            if (child.isDirectory() && child.getName() != null
                    && !child.getName().startsWith(".")) {
                collectSingerRoots(child, out, depth + 1);
            }
        }
    }

    private static boolean isSingerRoot(DocumentFile directory) {
        return directory.findFile("oto.ini") != null
                || directory.findFile("dsconfig.yaml") != null
                || directory.findFile("character.txt") != null
                || directory.findFile("character.yaml") != null;
    }

    /** フォルダー（SAF ツリー）を voiceDir 配下へ再帰コピー。 */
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

    /** 既存名と衝突したら "name (2)" のように採番。 */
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

    /** フォルダー名に使えない文字を落とす。 */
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
