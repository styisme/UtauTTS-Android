package org.utautts.mobile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 声库立绘读取，规则对齐 OpenUtau 的 Classic 声库：
 *
 * 1. {@code character.yaml}（与 character.txt 同目录）的顶层字段
 *    {@code portrait} / {@code image} / {@code portrait_opacity} / {@code portrait_height}；
 * 2. {@code character.txt}（UTAU 规范，默认 Shift-JIS）的 {@code image=}；
 * 3. 以上都没有时，才回落到文件名约定（character.png、char.png、portrait.png）与最大图片。
 *
 * 第 3 步是移动端兜底，OpenUtau 本身没有这份逻辑（没有配置就不显示立绘）。
 * 路径一律按声库根目录解析，拒绝绝对路径与 .. 越界。
 */
final class PortraitConfig {
    /** OpenUtau 的默认不透明度（character.yaml 未写时）。 */
    static final float DEFAULT_OPACITY = 0.67f;

    File image;
    /** 声库图标（character.yaml image / character.txt image / icon.bmp）；与立绘分开。 */
    File icon;
    float opacity = DEFAULT_OPACITY;
    /** 0 表示 OpenUtau 的默认策略：高于 800px 的图缩到 800px。 */
    int height;
    String name;

    private PortraitConfig() {
    }

    static PortraitConfig load(File bankDirectory) {
        PortraitConfig config = new PortraitConfig();
        File root = findConfigDirectory(bankDirectory);
        if (root == null) {
            return config;
        }

        String yamlPortrait = null;
        String yamlImage = null;
        File yaml = new File(root, "character.yaml");
        if (yaml.isFile()) {
            String text = readText(yaml, StandardCharsets.UTF_8);
            for (String line : text.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || line.startsWith(" ")) {
                    continue; // 只取顶层字段
                }
                String[] pair = splitKeyValue(trimmed, ':');
                if (pair == null) {
                    continue;
                }
                String key = pair[0].toLowerCase(Locale.ROOT);
                String value = unquote(pair[1]);
                if (key.equals("portrait")) {
                    yamlPortrait = value;
                } else if (key.equals("image")) {
                    yamlImage = value;
                } else if (key.equals("portrait_opacity")) {
                    try {
                        config.opacity = clamp(Float.parseFloat(value), 0f, 1f);
                    } catch (NumberFormatException ignored) {
                        // 保持默认
                    }
                } else if (key.equals("portrait_height")) {
                    try {
                        config.height = Math.max(0, Integer.parseInt(value));
                    } catch (NumberFormatException ignored) {
                        // 保持默认
                    }
                } else if (key.equals("name")) {
                    if (!value.isEmpty()) {
                        config.name = value;
                    }
                }
            }
        }

        String txtImage = null;
        String txtName = null;
        File txt = new File(root, "character.txt");
        if (txt.isFile()) {
            String text = readText(txt, Charset.forName("Shift_JIS"));
            for (String line : text.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                String[] pair = splitKeyValue(trimmed, '=');
                if (pair == null) {
                    pair = splitKeyValue(trimmed, ':');
                }
                if (pair == null) {
                    continue;
                }
                String key = pair[0].toLowerCase(Locale.ROOT);
                String value = unquote(pair[1]);
                if (key.equals("image")) {
                    txtImage = value;
                } else if (key.equals("name") || key.equals("名前")) {
                    txtName = value;
                }
            }
        }

        if (config.name == null || config.name.isEmpty()) {
            config.name = txtName;
        }

        // 卡片头像只认 image/icon，不拿整张立绘去缩略
        String configuredIcon = firstNonEmpty(yamlImage, txtImage);
        if (configuredIcon != null) {
            config.icon = resolveInside(root, configuredIcon);
        }
        if (config.icon == null) {
            config.icon = conventionalIcon(root);
        }

        // OpenUtau 优先 portrait；没有 portrait 时用 image（列表头像）兜底
        String configured = firstNonEmpty(yamlPortrait, yamlImage, txtImage);
        if (configured != null) {
            config.image = resolveInside(root, configured);
        }
        if (config.image == null) {
            config.image = conventionalImage(root);
        }
        return config;
    }

    /** character.txt / character.yaml 所在目录；声库根目录没有时向下找一层。 */
    private static File findConfigDirectory(File bankDirectory) {
        if (bankDirectory == null || !bankDirectory.isDirectory()) {
            return null;
        }
        if (new File(bankDirectory, "character.yaml").isFile()
                || new File(bankDirectory, "character.txt").isFile()) {
            return bankDirectory;
        }
        File[] children = bankDirectory.listFiles();
        if (children != null) {
            for (File child : children) {
                if (!child.isDirectory()) {
                    continue;
                }
                if (new File(child, "character.yaml").isFile()
                        || new File(child, "character.txt").isFile()) {
                    return child;
                }
            }
        }
        return bankDirectory;
    }

    /** 图标兜底：icon.* 优先；UTAU 常见的根目录小 bmp（如 Rei.bmp）也当图标。 */
    private static File conventionalIcon(File root) {
        String[] names = {"icon.png", "icon.jpg", "icon.jpeg", "icon.bmp", "Icon.bmp",
                "icon.webp", "character_icon.png"};
        for (String name : names) {
            File file = new File(root, name);
            if (file.isFile()) {
                return file;
            }
        }
        File[] children = root.listFiles();
        if (children != null) {
            for (File child : children) {
                String lower = child.getName().toLowerCase(Locale.ROOT);
                if (child.isFile() && lower.endsWith(".bmp") && child.length() <= 256 * 1024) {
                    return child;
                }
            }
        }
        return null;
    }

    /** 兜底：文件名约定 + 最大图片（不是 OpenUtau 行为，仅移动端保证有图可显示）。 */
    private static File conventionalImage(File root) {
        String[] names = {"character.png", "char.png", "portrait.png", "character.jpg",
                "char.jpg", "portrait.jpg", "character.webp", "portrait.webp"};
        for (String name : names) {
            File file = new File(root, name);
            if (file.isFile()) {
                return file;
            }
        }
        List<File> images = new ArrayList<>();
        collectImages(root, images, 1);
        if (images.isEmpty()) {
            return null;
        }
        images.sort(new Comparator<File>() {
            @Override
            public int compare(File left, File right) {
                return Long.compare(right.length(), left.length());
            }
        });
        for (File image : images) {
            if (image.length() > 64 * 1024) {
                return image;
            }
        }
        return images.get(0);
    }

    private static void collectImages(File directory, List<File> out, int depth) {
        File[] files = directory.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isDirectory() && depth > 0) {
                collectImages(file, out, depth - 1);
                continue;
            }
            String name = file.getName().toLowerCase(Locale.ROOT);
            if (name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")
                    || name.endsWith(".webp")) {
                out.add(file);
            }
        }
    }

    /** 解析相对路径；绝对路径或逃出根目录的一律拒绝。 */
    private static File resolveInside(File root, String relative) {
        try {
            String path = relative.replace('\\', '/');
            if (path.startsWith("/") || path.contains("..")) {
                return null;
            }
            File file = new File(root, path);
            String rootPath = root.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            if (!filePath.equals(rootPath) && !filePath.startsWith(rootPath + File.separator)) {
                return null;
            }
            return file.isFile() ? file : null;
        } catch (IOException ignored) {
            return null;
        }
    }

    private static String[] splitKeyValue(String line, char separator) {
        int index = line.indexOf(separator);
        if (index <= 0) {
            return null;
        }
        String key = line.substring(0, index).trim();
        String value = line.substring(index + 1).trim();
        // 去掉行尾注释（只处理 " #" 这样前面有空白的）
        int comment = value.indexOf(" #");
        if (comment >= 0) {
            value = value.substring(0, comment).trim();
        }
        if (key.isEmpty()) {
            return null;
        }
        return new String[]{key, value};
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static byte[] readBytes(File file) throws IOException {
        try (InputStream input = new FileInputStream(file)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) > 0) {
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    /** 先按 UTF-8 严格解码；失败或乱码再按备用编码（Shift-JIS）。 */
    private static String readText(File file, Charset fallback) {
        try {
            byte[] bytes = readBytes(file);
            if (bytes.length > 0 && bytes[0] == (byte) 0xEF) {
                return new String(bytes, StandardCharsets.UTF_8).replace("\uFEFF", "");
            }
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            String text = decoder.decode(ByteBuffer.wrap(bytes)).toString();
            if (text.contains("\uFFFD")) {
                return new String(bytes, fallback).replace("\uFEFF", "");
            }
            return text;
        } catch (CharacterCodingException error) {
            try {
                byte[] bytes = readBytes(file);
                return new String(bytes, fallback).replace("\uFEFF", "");
            } catch (IOException ignored) {
                return "";
            }
        } catch (IOException error) {
            return "";
        }
    }
}
