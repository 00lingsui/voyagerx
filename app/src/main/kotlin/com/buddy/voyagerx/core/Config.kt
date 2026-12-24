package com.buddy.voyagerx.core

import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * 可调参数。存放于数据目录下的 voyager_config.json，改完重启 Gemini App 生效。
 * 用 jadx 打开 Gemini APK 找到真实类名后填进来，即可从"启发式提取"切换到"精确提取"。
 */
data class Config(
    /** 离开页面时自动保存快照 */
    var autoSnapshot: Boolean = true,
    /** 是否显示悬浮球 */
    var bubbleVisible: Boolean = true,
    /** 探针模式：启动时把候选类名 / 资源 id 名导出到 probe_classes.txt */
    var probe: Boolean = false,
    /** 优先使用无障碍语义树（Jetpack Compose 界面建议开启） */
    var preferAccessibility: Boolean = false,
    /** 对话列表容器类名关键字，如 androidx.recyclerview.widget.RecyclerView */
    var containerClass: String = "",
    /** 单条消息的 View 类名关键字，如 ...conversation.MessageItemView */
    var itemClass: String = "",
    /** 用户气泡类名关键字（用于判定 role） */
    var userClass: String = "",
    /** 模型气泡类名关键字 */
    var modelClass: String = "",
    /** 输入框类名关键字（为空时自动找第一个 EditText） */
    var inputClass: String = "",
    /** 判定为"正文"的最小字符数，低于此值的 TextView 视为 UI 文案被丢弃 */
    var minTextLength: Int = 12
) {
    fun toJson(): JSONObject = JSONObject().apply {
        runCatching {
            put("autoSnapshot", autoSnapshot)
            put("bubbleVisible", bubbleVisible)
            put("probe", probe)
            put("preferAccessibility", preferAccessibility)
            put("containerClass", containerClass)
            put("itemClass", itemClass)
            put("userClass", userClass)
            put("modelClass", modelClass)
            put("inputClass", inputClass)
            put("minTextLength", minTextLength)
        }
    }

    fun save(file: File): Boolean = runCatching {
        Store.write(file, toJson().toString(2))
        true
    }.onFailure { t ->
        Log.e(TAG, "save config failed", t)
    }.getOrDefault(false)

    companion object {
        private const val TAG = "VoyagerX/Config"

        fun load(file: File?): Config {
            if (file == null || !file.exists()) return Config()
            return runCatching {
                val o = JSONObject(Store.read(file))
                Config(
                    autoSnapshot = o.optBoolean("autoSnapshot", true),
                    bubbleVisible = o.optBoolean("bubbleVisible", true),
                    probe = o.optBoolean("probe", false),
                    preferAccessibility = o.optBoolean("preferAccessibility", false),
                    containerClass = o.optString("containerClass", ""),
                    itemClass = o.optString("itemClass", ""),
                    userClass = o.optString("userClass", ""),
                    modelClass = o.optString("modelClass", ""),
                    inputClass = o.optString("inputClass", ""),
                    minTextLength = o.optInt("minTextLength", 12)
                )
            }.onFailure { t ->
                Log.e(TAG, "load config failed, using defaults", t)
            }.getOrDefault(Config())
        }
    }
}
