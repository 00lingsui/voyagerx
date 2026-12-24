package com.buddy.voyagerx.core

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import com.buddy.voyagerx.VoyagerModule
import com.buddy.voyagerx.data.Conv
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 导出：Markdown / JSON / 长图 PNG。
 * 优先写 MediaStore 公共目录（Downloads、Pictures），失败则退回 App 私有外部目录。
 */
object Exporter {

    private const val TAG = VoyagerModule.TAG
    private const val DIR_DOWNLOAD = "VoyagerX"
    private const val DIR_PICTURE = "VoyagerX"

    const val IMG_WIDTH = 900

    /** 长图最大高度，超过则截断（避免 Bitmap 占用内存过大） */
    const val IMG_MAX_HEIGHT = 9000

    /** 文件名安全化：只保留字母（含中日韩）、数字、点、下划线与连字符 */
    private val ILLEGAL_NAME_CHARS = Regex("[^\\p{L}\\p{N}\\p{Pd}._]")

    // ------------------------------------------------------------ 文本格式

    fun toMarkdown(c: Conv): String = buildString {
        append("# ").append(c.title.ifEmpty { "未命名对话" }).append("\n\n")
        append("> VoyagerX 导出 · ").append(fmt(c.updatedAt)).append(" · ").append(c.size).append(" 条消息\n\n")
        for (m in c.messages) {
            append("## ").append(if (m.isUser) "我" else "Gemini").append("\n\n")
            append(m.text).append("\n\n")
        }
    }

    fun toJson(c: Conv): String = JSONObject().apply {
        runCatching {
            put("id", c.id)
            put("title", c.title)
            put("createdAt", c.createdAt)
            put("updatedAt", c.updatedAt)
            put("starred", c.starred)
            put("folder", c.folder)
            put("messages", JSONArray().apply {
                c.messages.forEach { m ->
                    put(JSONObject().apply {
                        put("role", m.role)
                        put("text", m.text)
                        put("time", m.time)
                    })
                }
            })
        }
    }.toString(2)

    fun toJson(store: Store?, convs: List<Conv>): String = JSONObject().apply {
        runCatching {
            put("exportedAt", System.currentTimeMillis())
            put("source", "VoyagerX")
            put("conversations", JSONArray().apply {
                convs.forEach { put(JSONObject(toJson(it))) }
            })
            if (store != null) {
                put("prompts", JSONArray().apply {
                    store.prompts.forEach { pr ->
                        put(JSONObject().apply {
                            put("id", pr.id)
                            put("title", pr.title)
                            put("content", pr.content)
                        })
                    }
                })
            }
        }
    }.toString(2)

    // ------------------------------------------------------------ 长图渲染

    /**
     * 把对话重排成一张长图。注意：这是对已提取文本的重排版，
     * 不是对 App 界面的截图（Compose 界面无法可靠地整屏截取）。
     */
    fun renderLongImage(c: Conv): Bitmap {
        val pad = 48
        val inner = 28
        val textW = IMG_WIDTH - pad * 2 - inner * 2

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF111418.toInt()
            textSize = 40f
            isFakeBoldText = true
        }
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF6B7280.toInt()
            textSize = 26f
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1F2328.toInt()
            textSize = 30f
        }

        val layouts = mutableListOf<StaticLayout>()
        val labelLayouts = mutableListOf<StaticLayout>()
        val roles = mutableListOf<Boolean>()

        val title = c.title.ifEmpty { "未命名对话" }
        val titleLayout = buildLayout(title, titlePaint, IMG_WIDTH - pad * 2)
        var height = pad + titleLayout.height + 16

        val metaLayout = buildLayout(
            "VoyagerX · ${fmt(c.updatedAt)} · ${c.size} 条",
            labelPaint,
            IMG_WIDTH - pad * 2
        )
        height += metaLayout.height + 28

        var truncated = false
        for (m in c.messages) {
            val label = buildLayout(if (m.isUser) "我" else "Gemini", labelPaint, textW)
            val body = buildLayout(m.text, bodyPaint, textW)
            val blockH = label.height + 8 + body.height + inner * 2 + 20
            if (height + blockH > IMG_MAX_HEIGHT) {
                truncated = true
                break
            }
            layouts.add(body)
            labelLayouts.add(label)
            roles.add(m.isUser)
            height += blockH
        }
        if (truncated) height += 80
        height += pad

        val bmp = Bitmap.createBitmap(IMG_WIDTH, height.coerceAtLeast(400), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)

        var y = pad
        canvas.save()
        canvas.translate(pad.toFloat(), y.toFloat())
        titleLayout.draw(canvas)
        canvas.restore()
        y += titleLayout.height + 16

        canvas.save()
        canvas.translate(pad.toFloat(), y.toFloat())
        metaLayout.draw(canvas)
        canvas.restore()
        y += metaLayout.height + 28

        val userCard = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8F0FE.toInt() }
        val modelCard = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4F5F7.toInt() }

        for (i in layouts.indices) {
            val body = layouts[i]
            val label = labelLayouts[i]
            val cardH = label.height + 8 + body.height + inner * 2
            val rect = RectF(pad.toFloat(), y.toFloat(), (IMG_WIDTH - pad).toFloat(), (y + cardH).toFloat())
            canvas.drawRoundRect(rect, 24f, 24f, if (roles[i]) userCard else modelCard)
            canvas.save()
            canvas.translate((pad + inner).toFloat(), (y + inner).toFloat())
            label.draw(canvas)
            canvas.translate(0f, (label.height + 8).toFloat())
            body.draw(canvas)
            canvas.restore()
            y += cardH + 20
        }

        if (truncated) {
            val tail = buildLayout("（内容过长，已截断）", labelPaint, IMG_WIDTH - pad * 2)
            canvas.save()
            canvas.translate(pad.toFloat(), (y + 20).toFloat())
            tail.draw(canvas)
            canvas.restore()
        }
        return bmp
    }

    private fun buildLayout(text: String, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(100))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(6f, 1.0f)
            .setIncludePad(false)
            .build()

    // ------------------------------------------------------------ 落盘

    fun saveMarkdown(ctx: Context, c: Conv): Uri? =
        saveText(ctx, "${safeName(c.title)}.md", "text/markdown", toMarkdown(c))

    fun saveJson(ctx: Context, store: Store?, convs: List<Conv>): Uri? {
        val name = if (convs.size == 1) {
            "${safeName(convs[0].title)}.json"
        } else {
            "voyagerx-export-${stamp()}.json"
        }
        return saveText(ctx, name, "application/json", toJson(store, convs))
    }

    fun savePng(ctx: Context, c: Conv): Uri? {
        val bmp = renderLongImage(c)
        val name = "${safeName(c.title)}-${stamp()}.png"
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    val cv = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, name)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(
                            MediaStore.Images.Media.RELATIVE_PATH,
                            "${Environment.DIRECTORY_PICTURES}${File.separator}$DIR_PICTURE"
                        )
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
                    if (uri != null) {
                        ctx.contentResolver.openOutputStream(uri)?.use { os ->
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, os)
                        }
                        cv.clear()
                        cv.put(MediaStore.Images.Media.IS_PENDING, 0)
                        ctx.contentResolver.update(uri, cv, null, null)
                        return uri
                    }
                }.onFailure { Log.e(TAG, "MediaStore png failed, fallback", it) }
            }

            // 兜底：App 私有外部目录
            return runCatching {
                val dir = File(VoyagerRuntime.resolveDir(ctx), "export").apply { mkdirs() }
                val f = File(dir, name)
                FileOutputStream(f).use { os ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, os)
                }
                Uri.fromFile(f)
            }.onFailure { Log.e(TAG, "png fallback failed", it) }.getOrNull()
        } finally {
            bmp.recycle()
        }
    }

    fun saveText(ctx: Context, name: String, mime: String, content: String): Uri? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val cv = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DOWNLOADS}${File.separator}$DIR_DOWNLOAD"
                    )
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                if (uri != null) {
                    ctx.contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(content.toByteArray(StandardCharsets.UTF_8))
                    }
                    cv.clear()
                    cv.put(MediaStore.Downloads.IS_PENDING, 0)
                    ctx.contentResolver.update(uri, cv, null, null)
                    return uri
                }
            }.onFailure { Log.e(TAG, "MediaStore text failed, fallback", it) }
        }

        return runCatching {
            val dir = File(VoyagerRuntime.resolveDir(ctx), "export").apply { mkdirs() }
            val f = File(dir, name)
            Store.write(f, content)
            Uri.fromFile(f)
        }.onFailure { Log.e(TAG, "text fallback failed", it) }.getOrNull()
    }

    // ------------------------------------------------------------ 工具

    private fun safeName(raw: String?): String {
        val base = raw?.trim().orEmpty().ifEmpty { "conversation" }
        val clean = ILLEGAL_NAME_CHARS.replace(base, "_")
        return if (clean.length > 60) clean.take(60) else clean
    }

    private fun stamp(): String =
        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault()).format(Date())

    fun fmt(millis: Long): String =
        if (millis <= 0L) "-" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))

    fun dayLabel(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(millis))
}
