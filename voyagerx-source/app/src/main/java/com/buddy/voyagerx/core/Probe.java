package com.buddy.voyagerx.core;

import android.content.Context;
import android.util.Log;

import com.buddy.voyagerx.VoyagerModule;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import dalvik.system.DexFile;

/**
 * 探针模式：把 Gemini APK 里"看起来跟对话有关"的类名与资源 id 名导出成 txt，
 * 供你在 jadx 里对照着填 voyager_config.json，把启发式提取升级成精确提取。
 *
 * <p>只在 config.probe=true 时于 App 启动时执行一次。</p>
 */
public final class Probe {

    private static final String TAG = VoyagerModule.TAG;

    private static final String[] CLASS_KEYWORDS = {
            "message", "chat", "conversation", "prompt", "turn", "response", "query",
            "thread", "bubble", "composer", "input", "bard", "gemini", "reply", "answer"
    };

    private static final String[] ID_KEYWORDS = {
            "message", "chat", "conversation", "prompt", "input", "composer", "response",
            "query", "turn", "bubble", "send", "thread", "reply", "answer", "bard", "gemini"
    };

    private Probe() {
    }

    public static File dump(Context ctx, File dir) {
        File out = new File(dir, "probe_classes.txt");
        StringBuilder sb = new StringBuilder();
        sb.append("# VoyagerX probe output\n");
        sb.append("# package=").append(ctx.getPackageName()).append('\n');
        sb.append("# 用法：在 jadx 中搜索下列类名/资源 id，把命中的填入 voyager_config.json\n\n");

        sb.append("## 候选类名\n");
        try {
            Set<String> names = new TreeSet<>();
            List<String> apks = new ArrayList<>();
            apks.add(ctx.getApplicationInfo().sourceDir);
            String[] splits = ctx.getApplicationInfo().splitSourceDirs;
            if (splits != null) {
                apks.addAll(Arrays.asList(splits));
            }
            for (String apk : apks) {
                if (apk == null) {
                    continue;
                }
                try (DexFile dex = new DexFile(apk)) {
                    Enumeration<String> e = dex.entries();
                    while (e.hasMoreElements()) {
                        String n = e.nextElement();
                        String lower = n.toLowerCase();
                        for (String k : CLASS_KEYWORDS) {
                            if (lower.contains(k)) {
                                names.add(n);
                                break;
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "dex scan failed: " + apk, t);
                }
            }
            for (String n : names) {
                sb.append(n).append('\n');
            }
            sb.append("\n# 共 ").append(names.size()).append(" 个\n");
        } catch (Throwable t) {
            Log.e(TAG, "probe classes failed", t);
            sb.append("# 类名扫描失败：").append(t).append('\n');
        }

        sb.append("\n## 候选资源 id（R.id）\n");
        try {
            Class<?> idClass = Class.forName(ctx.getPackageName() + ".R$id", false, ctx.getClassLoader());
            Set<String> ids = new TreeSet<>();
            for (Field f : idClass.getDeclaredFields()) {
                String lower = f.getName().toLowerCase();
                for (String k : ID_KEYWORDS) {
                    if (lower.contains(k)) {
                        ids.add(f.getName());
                        break;
                    }
                }
            }
            for (String s : ids) {
                sb.append(s).append('\n');
            }
            sb.append("\n# 共 ").append(ids.size()).append(" 个\n");
        } catch (Throwable t) {
            Log.w(TAG, "probe R$id failed", t);
            sb.append("# R$id 扫描失败：").append(t).append('\n');
        }

        try {
            Store.write(out, sb.toString());
            return out;
        } catch (Throwable t) {
            Log.e(TAG, "write probe output failed", t);
            return null;
        }
    }
}
