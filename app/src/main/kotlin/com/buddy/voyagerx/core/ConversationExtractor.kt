package com.buddy.voyagerx.core

import android.app.Activity
import android.graphics.Rect
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import com.buddy.voyagerx.VoyagerModule
import com.buddy.voyagerx.data.Msg
import com.buddy.voyagerx.util.ViewUtil

/**
 * 对话提取器。
 *
 * Gemini App 的内部实现（尤其是 Compose 化之后）随时会变，因此这里不绑定任何具体类名，
 * 而是并行跑两条通用策略，取消息更多的一条：
 * 1. 视图树：挑出"包含最多长文本子节点"的 ViewGroup 当作对话列表，逐个子项取文本；
 * 2. 无障碍语义树：通过 AccessibilityNodeProvider 读叶子节点文本（Compose 也能读）。
 * 若你在 voyager_config.json 里填入了 jadx 查到的类名，则优先按类名精确匹配。
 */
object ConversationExtractor {

    private const val TAG = VoyagerModule.TAG
    private const val MAX_NODES = 4000
    private const val MAX_MESSAGES = 400

    fun extract(activity: Activity?, cfg: Config?): MutableList<Msg> {
        val root = activity?.window?.decorView ?: return mutableListOf()
        val config = cfg ?: Config()

        val byView = runCatching { collectByViewTree(root, config) }
            .onFailure { Log.w(TAG, "view-tree extraction failed", it) }
            .getOrDefault(emptyList())

        val byA11y = runCatching { collectByAccessibility(root, config) }
            .onFailure { Log.w(TAG, "accessibility extraction failed", it) }
            .getOrDefault(emptyList())

        Log.i(TAG, "extract candidates: view=${byView.size} a11y=${byA11y.size}")
        val best = if (config.preferAccessibility) {
            if (byA11y.size >= byView.size) byA11y else byView
        } else {
            if (byView.size >= byA11y.size) byView else byA11y
        }
        return dedupe(best)
    }

    // ------------------------------------------------------------ 策略一：视图树

    private fun collectByViewTree(root: View, cfg: Config): List<Msg> {
        var container = pickContainer(root, cfg) ?: return emptyList()
        // 容器只有 1 个孩子时（例如外层包了一层 SwipeRefreshLayout），往下钻
        var guard = 0
        while (container.childCount == 1 && container.getChildAt(0) is ViewGroup && guard++ < 6) {
            container = container.getChildAt(0) as ViewGroup
        }

        val cr = ViewUtil.screenRect(container)
        val screenW = root.resources.displayMetrics.widthPixels
        val out = mutableListOf<Msg>()
        for (i in 0 until container.childCount) {
            if (out.size >= MAX_MESSAGES) break
            val child = container.getChildAt(i) ?: continue
            if (child.visibility != View.VISIBLE || isOwnUi(child)) continue
            if (cfg.itemClass.isNotEmpty() && cfg.itemClass !in ViewUtil.className(child)) continue

            val text = ViewUtil.collectText(child, cfg.minTextLength)
            if (text.length < 2) continue
            out.add(Msg(roleOf(child, cr, screenW, cfg), text))
        }
        return out
    }

    /** 选出最像"对话列表"的 ViewGroup：正文 TextView 多 + 层级深 */
    private fun pickContainer(root: View, cfg: Config): ViewGroup? {
        var best: ViewGroup? = null
        var bestScore = 0
        for (v in ViewUtil.flatten(root, MAX_NODES)) {
            val g = v as? ViewGroup ?: continue
            if (isOwnUi(g) || g.childCount < 2) continue
            if (cfg.containerClass.isNotEmpty() && cfg.containerClass !in ViewUtil.className(g)) continue

            val bodies = ViewUtil.countBodyTexts(g, cfg.minTextLength)
            if (bodies < 2) continue

            val score = bodies * 10 + depthOf(g)
            if (score > bestScore) {
                bestScore = score
                best = g
            }
        }
        best?.let {
            Log.i(TAG, "container picked: ${ViewUtil.className(it)} score=$bestScore")
        }
        return best
    }

    private fun depthOf(view: View): Int {
        var d = 0
        var cur: View = view
        while (cur.parent is View && d <= 40) {
            cur = cur.parent as View
            d++
        }
        return d
    }

    /**
     * 角色判定：优先用配置的类名；否则按几何启发式——
     * 用户气泡通常较窄且靠右，模型回答通常接近满宽。
     */
    private fun roleOf(child: View, cr: Rect, screenW: Int, cfg: Config): String {
        val cls = ViewUtil.className(child)
        if (cfg.userClass.isNotEmpty() && cfg.userClass in cls) return "user"
        if (cfg.modelClass.isNotEmpty() && cfg.modelClass in cls) return "model"

        val vr = ViewUtil.screenRect(child)
        val cw = if (cr.width() > 0) cr.width() else screenW
        val narrow = vr.width() < cw * 0.82f
        val centerInContainer = vr.centerX() - cr.left
        return if (narrow && centerInContainer > cw * 0.5f) "user" else "model"
    }

    // ------------------------------------------------------------ 策略二：无障碍语义树

    private fun collectByAccessibility(root: View, cfg: Config): List<Msg> {
        val out = mutableListOf<Msg>()
        runCatching {
            val provider = root.accessibilityNodeProvider ?: return out
            val node = provider.createAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeProvider.HOST_VIEW_ID)
                ?: return out
            val screenW = root.resources.displayMetrics.widthPixels
            walkA11y(node, out, 0, screenW, cfg)
        }.onFailure { t ->
            Log.w(TAG, "a11y provider unavailable", t)
        }
        return out
    }

    private fun walkA11y(
        node: AccessibilityNodeInfo?,
        out: MutableList<Msg>,
        depth: Int,
        screenW: Int,
        cfg: Config
    ) {
        if (node == null || depth > 24 || out.size >= MAX_MESSAGES) return
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if (desc == "GemDock" || desc == "VoyagerX") return
        val raw = node.text?.toString()?.trim().orEmpty().ifEmpty { desc }
        if (raw.isNotEmpty() && node.childCount == 0 && raw.length >= cfg.minTextLength) {
            val r = Rect()
            node.getBoundsInScreen(r)
            val narrow = r.width() < screenW * 0.82f
            val right = screenW <= 0 || r.centerX() > screenW * 0.5f
            out.add(Msg(if (narrow && right) "user" else "model", raw))
        }
        for (i in 0 until node.childCount) {
            if (out.size >= MAX_MESSAGES) break
            walkA11y(node.getChild(i), out, depth + 1, screenW, cfg)
        }
    }

    // ------------------------------------------------------------ 清洗

    private fun dedupe(input: List<Msg>): MutableList<Msg> {
        val out = mutableListOf<Msg>()
        val seen = HashSet<String>()
        for (m in input) {
            val t = m.text.trim()
            if (t.isEmpty() || !seen.add(t)) continue
            val prev = out.lastOrNull()?.text?.trim()
            if (prev != null) {
                if (t in prev) continue
                if (prev in t) {
                    out[out.lastIndex] = m
                    continue
                }
            }
            out.add(m)
        }
        return out
    }

    /** 排除本模块自己注入的悬浮层，避免把面板文案当成对话（需沿父链向上找） */
    internal fun isOwnUi(view: View?): Boolean = ViewUtil.isOwnUi(view)
}
