package com.buddy.voyagerx.util

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.Checkable
import android.widget.EditText
import android.widget.TextView

/** 视图树相关的通用工具。全部无状态，便于在 Hook 回调里直接调用。 */
object ViewUtil {

    fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()

    fun className(view: View?): String = view?.javaClass?.name ?: ""

    /** 广度优先找出所有 View（含自身） */
    fun flatten(root: View?, limit: Int): List<View> {
        if (root == null) return emptyList()
        val out = ArrayList<View>()
        out.add(root)
        var i = 0
        while (i < out.size && out.size < limit) {
            val v = out[i++]
            if (v is ViewGroup) {
                for (k in 0 until v.childCount) {
                    if (out.size >= limit) break
                    out.add(v.getChildAt(k))
                }
            }
        }
        return out
    }

    /** 找第一个可见的输入框（支持按 inputClass 关键字优先匹配，自动跳过自身悬浮层） */
    fun findEditText(root: View?, inputClass: String = ""): EditText? {
        val candidates = flatten(root, 4000).filterIsInstance<EditText>().filter { v ->
            v.visibility == View.VISIBLE && v.isEnabled && !isOwnUi(v)
        }
        if (inputClass.isNotEmpty()) {
            candidates.firstOrNull { inputClass in className(it) }?.let { return it }
        }
        return candidates.firstOrNull()
    }

    /** 判断节点是否属于本模块自己注入的悬浮层 */
    fun isOwnUi(view: View?): Boolean {
        var cur = view
        var guard = 0
        while (cur != null && guard++ < 60) {
            if (cur.tag == "voyagerx") return true
            cur = cur.parent as? View
        }
        return false
    }

    /**
     * 递归收集一个子树内的文本。
     * 会跳过明显的控件文案（Button / 可点击且过短的文本），减少"复制、分享、赞"这类噪声。
     */
    fun collectText(root: View?, minLen: Int): String {
        val sb = StringBuilder()
        val seen = HashSet<String>()
        collect(root, sb, seen, minLen)
        return sb.toString().trim()
    }

    private fun collect(v: View?, sb: StringBuilder, seen: MutableSet<String>, minLen: Int) {
        if (v == null || v.visibility != View.VISIBLE) return
        if (v is TextView && v !is EditText) {
            val t = v.text?.toString()?.trim().orEmpty()
            val controlLike = v.isClickable || v is Button || v is Checkable
            if (t.isNotEmpty() && !(controlLike && t.length < minLen) && seen.add(t)) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(t)
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                collect(v.getChildAt(i), sb, seen, minLen)
            }
        }
    }

    /** 子树中"够长的正文 TextView"数量，用于挑选对话容器 */
    fun countBodyTexts(root: View?, minLen: Int): Int =
        flatten(root, 2000).count { v ->
            v is TextView &&
                v !is EditText &&
                v.visibility == View.VISIBLE &&
                (v.text?.toString()?.trim()?.length ?: 0) >= minLen
        }

    /** 视图在屏幕上的矩形（用于判定气泡左右对齐） */
    fun screenRect(v: View): Rect {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
    }
}

fun Context.dp(value: Float): Int = ViewUtil.dp(this, value)
fun Context.dp(value: Int): Int = ViewUtil.dp(this, value.toFloat())
