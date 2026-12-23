package com.buddy.voyagerx.core;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;

/**
 * 可调参数。存放于数据目录下的 voyager_config.json，改完重启 Gemini App 生效。
 * 用 jadx 打开 Gemini APK 找到真实类名后填进来，即可从"启发式提取"切换到"精确提取"。
 */
public final class Config {

    private static final String TAG = "VoyagerX/Config";

    /** 离开页面时自动保存快照 */
    public boolean autoSnapshot = true;
    /** 是否显示悬浮球 */
    public boolean bubbleVisible = true;
    /** 探针模式：启动时把候选类名 / 资源 id 名导出到 probe_classes.txt */
    public boolean probe = false;
    /** 优先使用无障碍语义树（Jetpack Compose 界面建议开启） */
    public boolean preferAccessibility = false;

    /** 对话列表容器类名关键字，如 androidx.recyclerview.widget.RecyclerView */
    public String containerClass = "";
    /** 单条消息的 View 类名关键字，如 ...conversation.MessageItemView */
    public String itemClass = "";
    /** 用户气泡类名关键字（用于判定 role） */
    public String userClass = "";
    /** 模型气泡类名关键字 */
    public String modelClass = "";
    /** 输入框类名关键字（为空时自动找第一个 EditText） */
    public String inputClass = "";
    /** 判定为"正文"的最小字符数，低于此值的 TextView 视为 UI 文案被丢弃 */
    public int minTextLength = 12;

    public static Config load(File f) {
        Config c = new Config();
        try {
            if (f != null && f.exists()) {
                JSONObject o = new JSONObject(Store.read(f));
                c.autoSnapshot = o.optBoolean("autoSnapshot", true);
                c.bubbleVisible = o.optBoolean("bubbleVisible", true);
                c.probe = o.optBoolean("probe", false);
                c.preferAccessibility = o.optBoolean("preferAccessibility", false);
                c.containerClass = o.optString("containerClass", "");
                c.itemClass = o.optString("itemClass", "");
                c.userClass = o.optString("userClass", "");
                c.modelClass = o.optString("modelClass", "");
                c.inputClass = o.optString("inputClass", "");
                c.minTextLength = o.optInt("minTextLength", 12);
            }
        } catch (Throwable t) {
            Log.e(TAG, "load config failed, using defaults", t);
        }
        return c;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("autoSnapshot", autoSnapshot);
            o.put("bubbleVisible", bubbleVisible);
            o.put("probe", probe);
            o.put("preferAccessibility", preferAccessibility);
            o.put("containerClass", containerClass);
            o.put("itemClass", itemClass);
            o.put("userClass", userClass);
            o.put("modelClass", modelClass);
            o.put("inputClass", inputClass);
            o.put("minTextLength", minTextLength);
        } catch (Throwable ignored) {
        }
        return o;
    }

    public boolean save(File f) {
        try {
            Store.write(f, toJson().toString(2));
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "save config failed", t);
            return false;
        }
    }
}
