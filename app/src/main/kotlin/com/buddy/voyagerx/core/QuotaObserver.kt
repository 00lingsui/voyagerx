package com.buddy.voyagerx.core

import android.app.Activity
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import com.buddy.voyagerx.VoyagerModule
import com.buddy.voyagerx.ui.OverlayController
import com.buddy.voyagerx.util.ViewUtil
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * 轻量前台观察器：在 Gemini 前台可见期间每 2.5 秒巡检一次：
 * 1. 从顶部栏识别当前选中的模型（如 Helium / Pro / Thinking / Flash / Deep Research / 绘图）；
 * 2. 对比当前会话的用户消息列表，发现新增发送轮次时自动 +1（首次进入历史会话不误计）；
 * 3. 扫描屏幕上的中英文限流提示横幅，命中后自动校准对应模型的重置倒计时。
 */
class QuotaObserver(private val rt: VoyagerRuntime) {

    private val handler = Handler(Looper.getMainLooper())
    private var hostRef: WeakReference<Activity>? = null
    private var running = false

    /** 上一次扫描到的会话首条消息 + 已见用户消息指纹（用于区分“切到旧对话”与“新发一条消息”） */
    private var lastFirstMsg: String? = null
    private val seenUserMsgs = HashSet<String>()
    private var initializedForPage = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val act = hostRef?.get()
            if (act == null || act.isFinishing || act.isDestroyed) {
                stop()
                return
            }
            runCatching { scanOnce(act) }
                .onFailure { Log.w(TAG, "quota scan failed", it) }
            if (running) {
                handler.postDelayed(this, SCAN_INTERVAL_MS)
            }
        }
    }

    fun start(activity: Activity) {
        val prev = hostRef?.get()
        if (prev !== activity) {
            hostRef = WeakReference(activity)
            resetSessionBaseline()
        }
        if (!running) {
            running = true
            handler.removeCallbacks(tickRunnable)
            handler.postDelayed(tickRunnable, 1200L)
        }
    }

    fun stop(activity: Activity? = null) {
        if (activity != null && hostRef?.get() !== activity) return
        running = false
        handler.removeCallbacks(tickRunnable)
    }

    fun resetSessionBaseline() {
        lastFirstMsg = null
        seenUserMsgs.clear()
        initializedForPage = false
    }

    /** 立即执行一次模型识别 + 限流检查（供面板「刷新识别」按钮调用） */
    fun refreshNow(activity: Activity): String {
        val root = activity.window?.decorView ?: return rt.quota?.activeModelKey ?: "pro"
        val detected = detectActiveModel(root)
        val qs = rt.quota
        if (qs != null && detected != null) {
            qs.activeModelKey = detected.first
            qs.getOrCreate(detected.first, detected.second)
            rt.persistQuota()
            OverlayController.refreshHandleStyle(activity, rt)
        }
        checkRateLimitBanner(root, activity)
        return rt.quota?.activeModelKey ?: "pro"
    }

    private fun scanOnce(activity: Activity) {
        val qs = rt.quota ?: return
        val root = activity.window?.decorView ?: return

        // 1) 识别当前模型
        detectActiveModel(root)?.let { (key, label) ->
            if (qs.activeModelKey != key) {
                qs.activeModelKey = key
                qs.getOrCreate(key, label)
                rt.persistQuota()
                OverlayController.refreshHandleStyle(activity, rt)
                Log.i(TAG, "detected active model: $label ($key)")
            }
        }

        // 2) 检查限流提示横幅
        checkRateLimitBanner(root, activity)

        // 3) 监听新发送的用户消息（自动计次）
        val msgs = ConversationExtractor.extract(activity, rt.config)
        val userTexts = msgs.filter { it.isUser }.map { it.text.trim() }.filter { it.isNotEmpty() }
        val firstMsg = msgs.firstOrNull()?.text?.trim()

        if (!initializedForPage) {
            lastFirstMsg = firstMsg
            seenUserMsgs.clear()
            seenUserMsgs.addAll(userTexts)
            initializedForPage = true
            return
        }

        // 若首条消息变了且之前不是空页面，说明用户切换到了另一个历史对话，重置基线而不计次
        if (lastFirstMsg != null && firstMsg != null && firstMsg != lastFirstMsg) {
            lastFirstMsg = firstMsg
            seenUserMsgs.clear()
            seenUserMsgs.addAll(userTexts)
            return
        }
        if (lastFirstMsg == null && firstMsg != null) {
            lastFirstMsg = firstMsg
        }

        val newlyAdded = userTexts.filter { it !in seenUserMsgs }
        if (newlyAdded.isNotEmpty()) {
            seenUserMsgs.addAll(newlyAdded)
            // 仅在新增 1~2 条时计为真实发送（防止历史对话突然整屏加载出 10+ 条导致误计）
            if (newlyAdded.size <= 2) {
                val modelKey = qs.activeModelKey
                if (qs.recordAutoUsage(modelKey)) {
                    rt.persistQuota()
                    OverlayController.refreshHandleStyle(activity, rt)
                    Log.i(TAG, "auto-recorded usage for $modelKey (used=${qs.activeModel().used()}/${qs.activeModel().limit})")
                }
            }
        }
    }

    private fun checkRateLimitBanner(root: View, activity: Activity) {
        val qs = rt.quota ?: return
        val candidates = collectAllVisibleTexts(root)
        for (txt in candidates) {
            val resetMs = QuotaStore.parseRateLimitResetMs(txt) ?: continue
            val modelKey = detectModelKeyFromText(txt) ?: qs.activeModelKey
            if (qs.applyRateLimit(modelKey, resetMs, txt)) {
                rt.persistQuota()
                OverlayController.refreshHandleStyle(activity, rt)
                val rem = qs.getOrCreate(modelKey).resetRemainingMs()
                runCatching {
                    Toast.makeText(
                        activity,
                        "GemDock：已识别限流（${qs.getOrCreate(modelKey).label}），约 ${QuotaStore.formatDuration(rem)} 后重置",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                Log.i(TAG, "rate-limit calibrated for $modelKey: $txt")
                break
            }
        }
    }

    /**
     * 从屏幕顶部 22% 区域识别当前模型名称（如 "Gemini Helium"、"2.5 Pro"、"Thinking"、"Flash" 等）。
     * 返回 Pair(normalizedKey, displayLabel)。
     */
    private fun detectActiveModel(root: View): Pair<String, String>? {
        val screenH = root.resources.displayMetrics.heightPixels
        val topCutoff = (screenH * 0.24f).toInt()
        val topTexts = collectTopTexts(root, topCutoff)
        for (raw in topTexts) {
            val parsed = parseModelHeader(raw)
            if (parsed != null) return parsed
        }
        return null
    }

    private fun collectTopTexts(root: View, topCutoff: Int): List<String> {
        val out = LinkedHashSet<String>()
        // 1) ViewTree
        for (v in ViewUtil.flatten(root, 1500)) {
            if (v !is TextView || v is EditText || v.visibility != View.VISIBLE || ViewUtil.isOwnUi(v)) continue
            val r = ViewUtil.screenRect(v)
            if (r.top in 0..topCutoff && r.height() > 0) {
                val t = v.text?.toString()?.trim().orEmpty()
                if (t.length in 2..48) out.add(t)
            }
        }
        // 2) AccessibilityNodeProvider（适配 Jetpack Compose 顶栏）
        runCatching {
            val provider = root.accessibilityNodeProvider ?: return@runCatching
            val node = provider.createAccessibilityNodeInfo(AccessibilityNodeProvider.HOST_VIEW_ID) ?: return@runCatching
            walkTopA11y(node, topCutoff, out, 0)
        }
        return out.toList()
    }

    private fun walkTopA11y(node: AccessibilityNodeInfo?, topCutoff: Int, out: MutableSet<String>, depth: Int) {
        if (node == null || depth > 14 || out.size > 40) return
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r.top <= topCutoff) {
            val t = node.text?.toString()?.trim().orEmpty()
                .ifEmpty { node.contentDescription?.toString()?.trim().orEmpty() }
            if (t.length in 2..48 && t != "GemDock" && t != "VoyagerX") {
                out.add(t)
            }
        }
        for (i in 0 until node.childCount) {
            walkTopA11y(node.getChild(i), topCutoff, out, depth + 1)
        }
    }

    private fun collectAllVisibleTexts(root: View): List<String> {
        val out = LinkedHashSet<String>()
        for (v in ViewUtil.flatten(root, 1500)) {
            if (v !is TextView || v is EditText || v.visibility != View.VISIBLE || ViewUtil.isOwnUi(v)) continue
            val t = v.text?.toString()?.trim().orEmpty()
            if (t.length in 8..300) out.add(t)
        }
        runCatching {
            val provider = root.accessibilityNodeProvider ?: return@runCatching
            val node = provider.createAccessibilityNodeInfo(AccessibilityNodeProvider.HOST_VIEW_ID) ?: return@runCatching
            walkLimitA11y(node, out, 0)
        }
        return out.toList()
    }

    private fun walkLimitA11y(node: AccessibilityNodeInfo?, out: MutableSet<String>, depth: Int) {
        if (node == null || depth > 18 || out.size > 120) return
        val t = node.text?.toString()?.trim().orEmpty()
        if (t.length in 8..300) out.add(t)
        for (i in 0 until node.childCount) {
            walkLimitA11y(node.getChild(i), out, depth + 1)
        }
    }

    companion object {
        private const val TAG = VoyagerModule.TAG
        private const val SCAN_INTERVAL_MS = 2500L

        internal fun parseModelHeader(raw: String): Pair<String, String>? {
            val clean = raw.replace("∨", "").replace("▾", "").trim()
            val lower = clean.lowercase(Locale.ROOT)
            return when {
                "deep research" in lower || "深度研究" in clean -> "deep_research" to "Deep Research"
                "thinking" in lower || "思考" in clean -> "thinking" to "Thinking"
                "helium" in lower -> "helium" to "Helium"
                "imagen" in lower || "veo" in lower || "绘图" in clean || "生成图片" in clean -> "image" to "绘图"
                "flash" in lower -> "flash" to "Flash"
                "pro" in lower || "ultra" in lower || "advanced" in lower -> "pro" to "Pro"
                lower.startsWith("gemini ") && clean.length in 8..28 -> {
                    val sub = clean.removePrefix("Gemini").removePrefix("gemini").trim()
                    if (sub.isNotEmpty() && sub.none { it == '·' || it == '。' }) {
                        sub.lowercase(Locale.ROOT).replace(' ', '_') to sub
                    } else {
                        null
                    }
                }
                else -> null
            }
        }

        private fun detectModelKeyFromText(text: String): String? {
            val lower = text.lowercase(Locale.ROOT)
            return when {
                "deep research" in lower || "深度研究" in text -> "deep_research"
                "thinking" in lower || "思考" in text -> "thinking"
                "helium" in lower -> "helium"
                "imagen" in lower || "绘图" in text || "图片" in text -> "image"
                "flash" in lower -> "flash"
                "pro" in lower || "ultra" in lower -> "pro"
                else -> null
            }
        }
    }
}
