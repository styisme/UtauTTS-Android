package org.utautts.mobile;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 扫描 files/data/voice 下已安装的声库，用于设置页选择 Android TTS 声库。
 *
 * 不启动 Go 引擎：设置页打开时要快，目录名就是引擎使用的 voicebank id
 * （与 ChatActivity.bankDirectory 的兜底规则一致）。
 */
public final class VoicebankCatalog {
    public static final class Bank {
        public final String id;
        public final String name;

        Bank(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private VoicebankCatalog() {
    }

    public static List<Bank> list(Context context) {
        List<Bank> result = new ArrayList<>();
        File root = EngineRuntime.voiceDir(context);
        File[] children = root.listFiles();
        if (children == null) {
            return result;
        }
        for (File child : children) {
            if (!child.isDirectory()) {
                continue;
            }
            String name = PortraitConfig.load(child).name;
            if (name == null || name.trim().isEmpty()) {
                name = child.getName();
            }
            result.add(new Bank(child.getName(), name));
        }
        Collections.sort(result, new Comparator<Bank>() {
            @Override
            public int compare(Bank left, Bank right) {
                return left.name.compareToIgnoreCase(right.name);
            }
        });
        return result;
    }
}
