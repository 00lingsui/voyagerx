package com.buddy.voyagerx.core

import android.content.Context
import android.util.Log
import com.buddy.voyagerx.VoyagerModule
import dalvik.system.DexFile
import java.io.File
import java.util.TreeSet

/**
 * 探针模式：把 Gemini APK 里"看起来跟对话有关"的类名与资源 id 名导出成 txt，
 * 供你在 jadx 里对照着填 voyager_config.json，把启发式提取升级成精确提取。
 *
 * 只在 config.probe=true 时于 App 启动时执行一次。
 */
object Probe {

    private const val TAG = VoyagerModule.TAG

    private val CLASS_KEYWORDS = arrayOf(
        "message", "chat", "conversation", "prompt", "turn", "response", "query",
        "thread", "bubble", "composer", "input", "bard", "gemini", "reply", "answer"
    )

    private val ID_KEYWORDS = arrayOf(
        "message", "chat", "conversation", "prompt", "input", "composer", "response",
        "query", "turn", "bubble", "send", "thread", "reply", "answer", "bard", "gemini"
    )

    @Suppress("DEPRECATION")
    fun dump(ctx: Context, dir: File): File? {
        val out = File(dir, "probe_classes.txt")
        val sb = StringBuilder().apply {
            appendLine("# VoyagerX probe output")
            appendLine("# package=${ctx.packageName}")
            appendLine("# 用法：在 jadx 中搜索下列类名/资源 id，把命中的填入 voyager_config.json")
            appendLine()
            appendLine("## 候选类名")
        }

        runCatching {
            val names = TreeSet<String>()
            val apks = buildList {
                ctx.applicationInfo.sourceDir?.let(::add)
                ctx.applicationInfo.splitSourceDirs?.let(::addAll)
            }
            for (apk in apks) {
                runCatching {
                    val dex = DexFile(apk)
                    try {
                        val entries = dex.entries()
                        while (entries.hasMoreElements()) {
                            val name = entries.nextElement()
                            val lower = name.lowercase()
                            if (CLASS_KEYWORDS.any { it in lower }) {
                                names.add(name)
                            }
                        }
                    } finally {
                        dex.close()
                    }
                }.onFailure { t ->
                    Log.w(TAG, "dex scan failed: $apk", t)
                }
            }
            names.forEach { sb.appendLine(it) }
            sb.appendLine()
            sb.appendLine("# 共 ${names.size} 个")
        }.onFailure { t ->
            Log.e(TAG, "probe classes failed", t)
            sb.appendLine("# 类名扫描失败：$t")
        }

        sb.appendLine()
        sb.appendLine("## 候选资源 id（R.id）")
        runCatching {
            val idClass = Class.forName("${ctx.packageName}.R\$id", false, ctx.classLoader)
            val ids = TreeSet<String>()
            for (field in idClass.declaredFields) {
                val lower = field.name.lowercase()
                if (ID_KEYWORDS.any { it in lower }) {
                    ids.add(field.name)
                }
            }
            ids.forEach { sb.appendLine(it) }
            sb.appendLine()
            sb.appendLine("# 共 ${ids.size} 个")
        }.onFailure { t ->
            Log.w(TAG, "probe R\$id failed", t)
            sb.appendLine("# R\$id 扫描失败：$t")
        }

        return runCatching {
            Store.write(out, sb.toString())
            out
        }.onFailure { t ->
            Log.e(TAG, "write probe output failed", t)
        }.getOrNull()
    }
}
